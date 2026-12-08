import SandGuardCore
import SwiftUI
import UIKit

/// Saved logins, behind the same unlock the session screen uses.
struct CredentialsTab: View {
    @EnvironmentObject private var state: AppState
    @EnvironmentObject private var credentials: CredentialStore
    @EnvironmentObject private var gate: BiometricGate
    @Environment(\.colorScheme) private var scheme

    @State private var editing: SiteCredential?
    @State private var pendingDelete: SiteCredential?
    @State private var revealed: Set<String> = []

    var body: some View {
        VStack(spacing: 0) {
            ScreenHeader(L("logins_title"))

            if !gate.isUnlocked {
                locked
            } else {
                list
            }
        }
        .background(Sand.background(scheme))
        .sheet(item: Binding(get: { editing.map(EditableCredential.init) }, set: { editing = $0?.credential })) { item in
            CredentialEditor(credential: item.credential) { saved in
                credentials.upsert(saved)
                editing = nil
            } onCancel: {
                editing = nil
            }
        }
        .alert(
            L("login_delete_title"),
            isPresented: Binding(get: { pendingDelete != nil }, set: { if !$0 { pendingDelete = nil } })
        ) {
            Button(L("delete"), role: .destructive) {
                pendingDelete.map { credentials.delete($0.id) }
                pendingDelete = nil
            }
            Button(L("cancel"), role: .cancel) { pendingDelete = nil }
        } message: {
            Text(L("login_delete_message", pendingDelete?.displayName() ?? ""))
        }
    }

    private var locked: some View {
        VStack(spacing: 16) {
            Spacer()
            IconTile(systemImage: "lock.fill", size: 56)
            Text(L("unlock_reason_view"))
                .font(.subheadline)
                .foregroundStyle(Sand.onSurfaceVariant(scheme))
            PrimaryButton(text: L("unlock_title"), systemImage: "faceid") { unlock() }
                .frame(maxWidth: 240)
            Spacer()
        }
        .padding(.horizontal, Sand.Spec.screenPadding)
        .onAppear(perform: unlock)
    }

    private var list: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    Text(L("logins_help"))
                        .font(.footnote)
                        .foregroundStyle(Sand.faint(scheme))

                    if credentials.credentials.isEmpty {
                        Text(L("logins_empty"))
                            .font(.subheadline)
                            .foregroundStyle(Sand.onSurfaceVariant(scheme))
                            .padding(.top, 20)
                    }

                    ForEach(credentials.credentials, id: \.id) { credential in
                        CredentialRow(
                            credential: credential,
                            revealed: revealed.contains(credential.id),
                            onToggleReveal: {
                                if revealed.contains(credential.id) {
                                    revealed.remove(credential.id)
                                } else {
                                    revealed.insert(credential.id)
                                }
                            },
                            onCopyCode: { copyCode(credential) },
                            onEdit: { editing = credential },
                            onDelete: { pendingDelete = credential }
                        )
                    }
                }
                .padding(.horizontal, Sand.Spec.screenPadding)
                .padding(.vertical, 8)
            }

            PrimaryButton(text: L("login_add"), systemImage: "plus") {
                editing = SiteCredential(id: "", host: "")
            }
            .padding(.horizontal, Sand.Spec.screenPadding)
            .padding(.vertical, 12)
        }
    }

    private func unlock() {
        gate.require(reason: L("unlock_reason_view"), onUnlocked: {}) { message in
            state.say(message)
        }
    }

    private func copyCode(_ credential: SiteCredential) {
        guard let code = try? Totp.code(
            secret: credential.totpSecret,
            timeMillis: Int64(Date().timeIntervalSince1970 * 1000)
        ) else { return }
        UIPasteboard.general.string = code
        state.say(L("login_code_copied"))
    }
}

private struct EditableCredential: Identifiable {
    let credential: SiteCredential
    var id: String { credential.id.isEmpty ? "new" : credential.id }
    init(_ credential: SiteCredential) { self.credential = credential }
}

/// One saved login: who it is for, the password behind a tap, and its code.
private struct CredentialRow: View {
    let credential: SiteCredential
    let revealed: Bool
    let onToggleReveal: () -> Void
    let onCopyCode: () -> Void
    let onEdit: () -> Void
    let onDelete: () -> Void

    @Environment(\.colorScheme) private var scheme
    @State private var now = Date()

    private let tick = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        SandCard {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 12) {
                    IconTile(systemImage: "key.fill")
                    VStack(alignment: .leading, spacing: 2) {
                        Text(credential.displayName()).font(.body.weight(.medium))
                        MonoLine(text: credential.host, color: Sand.faint(scheme))
                        if credential.appliesToAnyUsername {
                            Text(L("login_any_username"))
                                .font(.caption)
                                .foregroundStyle(Sand.faint(scheme))
                        }
                    }
                    Spacer(minLength: 0)
                    Menu {
                        Button(L("login_edit"), action: onEdit)
                        Button(L("delete"), role: .destructive, action: onDelete)
                    } label: {
                        Image(systemName: "ellipsis")
                            .foregroundStyle(Sand.faint(scheme))
                            .frame(width: 32, height: 32)
                    }
                    .accessibilityLabel(L("menu"))
                }

                HStack(spacing: 10) {
                    MonoLine(
                        text: revealed ? credential.password : String(repeating: "•", count: 10),
                        color: Sand.onSurfaceVariant(scheme)
                    )
                    Button(revealed ? L("login_hide") : L("login_reveal"), action: onToggleReveal)
                        .font(.caption)
                    Spacer(minLength: 0)
                }

                if credential.hasTotp {
                    HStack(spacing: 10) {
                        Text(code)
                            .font(.system(.title3, design: .monospaced).weight(.semibold))
                            .foregroundStyle(Sand.primary(scheme))
                        Text(L("fill_seconds", remaining))
                            .font(.caption)
                            .foregroundStyle(Sand.faint(scheme))
                        Spacer(minLength: 0)
                        Button {
                            onCopyCode()
                        } label: {
                            Image(systemName: "doc.on.doc").font(.caption)
                        }
                    }
                    Text(L("login_totp_badge"))
                        .font(.caption2)
                        .foregroundStyle(Sand.faint(scheme))
                }
            }
            .padding(Sand.Spec.cardPadding)
        }
        .onReceive(tick) { now = $0 }
    }

    private var millis: Int64 { Int64(now.timeIntervalSince1970 * 1000) }
    private var code: String {
        (try? Totp.code(secret: credential.totpSecret, timeMillis: millis)) ?? "······"
    }
    private var remaining: Int { Totp.secondsRemaining(timeMillis: millis) }
}

/// Site, username, password, and an optional TOTP secret.
private struct CredentialEditor: View {
    let credential: SiteCredential
    let onSave: (SiteCredential) -> Void
    let onCancel: () -> Void

    @State private var host: String
    @State private var username: String
    @State private var password: String
    @State private var totpSecret: String
    @State private var label: String

    init(credential: SiteCredential, onSave: @escaping (SiteCredential) -> Void, onCancel: @escaping () -> Void) {
        self.credential = credential
        self.onSave = onSave
        self.onCancel = onCancel
        _host = State(initialValue: credential.host)
        _username = State(initialValue: credential.username)
        _password = State(initialValue: credential.password)
        _totpSecret = State(initialValue: credential.totpSecret)
        _label = State(initialValue: credential.label)
    }

    private var hostIsUsable: Bool {
        !CredentialMatcher.normaliseHost(host).isEmpty
    }

    /// A secret that is not base32 would produce codes the site rejects, and
    /// nothing about the screen would say why.
    private var totpIsUsable: Bool {
        totpSecret.isEmpty || Totp.isValidSecret(Totp.secretFromURI(totpSecret) ?? totpSecret)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(L("login_site"), text: $host)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    TextField(L("login_label"), text: $label)
                } footer: {
                    Text(hostIsUsable ? L("login_site_hint") : L("login_site_required"))
                        .foregroundStyle(hostIsUsable ? Sand.faint(.light) : Sand.danger)
                }

                Section {
                    TextField(L("login_username"), text: $username)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField(L("login_password"), text: $password)
                } footer: {
                    Text(L("login_any_username"))
                }

                Section {
                    TextField(L("login_totp"), text: $totpSecret)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                } footer: {
                    Text(totpIsUsable ? L("login_totp_badge") : L("login_totp_invalid"))
                        .foregroundStyle(totpIsUsable ? Sand.faint(.light) : Sand.danger)
                }
            }
            .navigationTitle(credential.id.isEmpty ? L("login_add") : L("login_edit"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(L("cancel"), action: onCancel)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L("save")) {
                        onSave(
                            SiteCredential(
                                id: credential.id,
                                host: host,
                                username: username,
                                password: password,
                                // A pasted otpauth:// URI carries the secret;
                                // taking it saves the user picking it out.
                                totpSecret: Totp.secretFromURI(totpSecret) ?? totpSecret,
                                label: label.trimmingCharacters(in: .whitespaces),
                                lastUsedAt: credential.lastUsedAt
                            )
                        )
                    }
                    .disabled(!hostIsUsable || !totpIsUsable)
                }
            }
        }
    }
}
