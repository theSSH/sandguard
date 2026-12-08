import SandGuardCore
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// Home: an address, a profile, and a way to start. Everything needed to open a
/// page is on one screen, and a saved page is one tap away.
struct ProfilesTab: View {
    @EnvironmentObject private var state: AppState
    @EnvironmentObject private var settings: SettingsStore
    @EnvironmentObject private var profiles: ProfileStore
    @EnvironmentObject private var bookmarks: BookmarkStore
    @EnvironmentObject private var credentials: CredentialStore
    @EnvironmentObject private var windows: OpenWindows
    @Environment(\.colorScheme) private var scheme

    @State private var address = ""
    @State private var pasteVisible = false
    @State private var pasteText = ""
    @State private var pasteName = ""
    @State private var filePicker = false
    @State private var pendingDelete: StoredProfile?

    private var target: String { Bookmarks.normaliseURL(address) }
    private var profile: StoredProfile? {
        profiles.profiles.first { $0.id == settings.defaultProfileId } ?? profiles.profiles.first
    }
    private var canOpen: Bool { Bookmarks.isUsable(target) && profile != nil }

    var body: some View {
        VStack(spacing: 0) {
            ScreenHeader(title: L("app_name")) {
                Image(systemName: "shield.fill").foregroundStyle(Sand.primary(scheme))
            }

            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    // Windows are the only way back to a page already open, so
                    // they go first: returning beats opening it again.
                    if !windows.windows.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            SectionHeader(L("home_open_windows"))
                            ForEach(windows.windows) { window in
                                OpenWindowRow(window: window) { windows.bringToFront(window.id) }
                            }
                        }
                    }

                    QuickOpenCard(
                        address: $address,
                        onGo: { if canOpen { open(target) } }
                    )

                    let recent = bookmarks.recent(2)
                    if !recent.isEmpty {
                        VStack(alignment: .leading, spacing: 10) {
                            SectionHeader(L("home_recent_favourites"))
                            ForEach(recent, id: \.id) { bookmark in
                                BookmarkRow(
                                    bookmark: bookmark,
                                    hasLogin: !credentials.candidatesFor(bookmark.url).isEmpty,
                                    profileName: profiles.profiles.first { $0.id == bookmark.profileId }?.name
                                ) { open(bookmark.url, profileId: bookmark.profileId) }
                            }
                        }
                    }

                    SectionHeader(title: L("home_profiles")) {
                        HStack(spacing: 14) {
                            HeaderAction(text: L("home_import")) { filePicker = true }
                            HeaderAction(text: L("import_from_text")) { pasteVisible = true }
                        }
                    }

                    if profiles.profiles.isEmpty {
                        Text(L("home_no_profile_yet"))
                            .font(.subheadline)
                            .foregroundStyle(Sand.onSurfaceVariant(scheme))
                    }

                    ForEach(profiles.profiles) { entry in
                        ProfileCard(
                            profile: entry,
                            facts: profiles.facts(of: entry),
                            isDefault: entry.id == profile?.id,
                            onMakeDefault: { settings.setDefaultProfile(entry.id) },
                            onDelete: { pendingDelete = entry }
                        )
                    }
                }
                .padding(.horizontal, Sand.Spec.screenPadding)
                .padding(.vertical, 8)
            }

            HStack(spacing: 10) {
                PrimaryButton(text: L("home_open"), systemImage: "bolt.fill", enabled: canOpen) {
                    open(target)
                }
                Button {
                    UIPasteboard.general.string = SandGuardLinkBuilder.openLink(
                        url: target,
                        profileRef: profile?.name,
                        clearBrowsingDataOnExit: settings.clearBrowsingDataOnExit
                    )
                    state.say(L("link_copied"))
                } label: {
                    Image(systemName: "doc.on.doc")
                        .frame(width: Sand.Spec.buttonHeight, height: Sand.Spec.buttonHeight)
                        .background(Sand.surfaceVariant(scheme))
                        .clipShape(RoundedRectangle(cornerRadius: Sand.Spec.buttonCorner, style: .continuous))
                }
                .accessibilityLabel(L("copy_link"))
                .disabled(!Bookmarks.isUsable(target))
            }
            .padding(.horizontal, Sand.Spec.screenPadding)
            .padding(.vertical, 12)
        }
        .background(Sand.background(scheme))
        .fileImporter(isPresented: $filePicker, allowedContentTypes: [.item]) { result in
            guard case let .success(url) = result else { return }
            importFile(url)
        }
        .sheet(isPresented: $pasteVisible) { pasteSheet }
        .alert(
            L("delete_profile_title"),
            isPresented: Binding(get: { pendingDelete != nil }, set: { if !$0 { pendingDelete = nil } })
        ) {
            Button(L("delete"), role: .destructive) {
                pendingDelete.map { profiles.delete($0.id) }
                pendingDelete = nil
            }
            Button(L("cancel"), role: .cancel) { pendingDelete = nil }
        } message: {
            Text(L("delete_profile_message", pendingDelete?.name ?? ""))
        }
    }

    /// A saved page can be pinned to a profile; a typed address uses the default.
    private func open(_ url: String, profileId: String? = nil) {
        let chosen = profileId.flatMap { id in profiles.profiles.first { $0.id == id } } ?? profile
        guard let chosen else { return }
        state.accept(url: url, profileId: chosen.id)
    }

    private func importFile(_ url: URL) {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        do {
            let text = try String(contentsOf: url, encoding: .utf8)
            let profile = try profiles.importProfile(configText: text, name: url.lastPathComponent)
            state.say(L("import_added", profile.name))
        } catch {
            state.say(messageFor(error))
        }
    }

    private var pasteSheet: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(L("import_dialog_name"), text: $pasteName)
                    TextEditor(text: $pasteText).frame(minHeight: 180)
                } footer: {
                    Text(L("import_dialog_hint"))
                }
            }
            .navigationTitle(L("import_dialog_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(L("cancel")) { pasteVisible = false }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L("add")) {
                        do {
                            let profile = try profiles.importProfile(
                                configText: pasteText,
                                name: pasteName.isEmpty ? nil : pasteName
                            )
                            state.say(L("import_added", profile.name))
                            pasteVisible = false
                            pasteText = ""
                            pasteName = ""
                        } catch {
                            state.say(messageFor(error))
                        }
                    }
                    .disabled(pasteText.isEmpty)
                }
            }
        }
    }
}

/// The address field and the two session-default chips beside it.
private struct QuickOpenCard: View {
    @Binding var address: String
    let onGo: () -> Void

    @EnvironmentObject private var settings: SettingsStore
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        SandCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 10) {
                    Image(systemName: "link").foregroundStyle(Sand.faint(scheme))
                    TextField(L("url_hint"), text: $address)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .onSubmit(onGo)
                    Button {
                        address = UIPasteboard.general.string ?? address
                    } label: {
                        Image(systemName: "doc.on.clipboard").foregroundStyle(Sand.faint(scheme))
                    }
                    .accessibilityLabel(L("home_paste"))
                }

                HStack(spacing: 8) {
                    SandChip(
                        text: L("clear_on_exit_chip"),
                        systemImage: "trash",
                        selected: settings.clearBrowsingDataOnExit
                    ) {
                        settings.setClearBrowsingDataOnExit(!settings.clearBrowsingDataOnExit)
                    }
                }
            }
            .padding(Sand.Spec.cardPadding)
        }
    }

}

/// One profile, with what it does and how to make it the default.
private struct ProfileCard: View {
    let profile: StoredProfile
    let facts: WgProfileFacts?
    let isDefault: Bool
    let onMakeDefault: () -> Void
    let onDelete: () -> Void

    @Environment(\.colorScheme) private var scheme
    @State private var expanded = false

    var body: some View {
        SandCard(selected: isDefault) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 10) {
                    Image(systemName: isDefault ? "largecircle.fill.circle" : "circle")
                        .foregroundStyle(isDefault ? Sand.primary(scheme) : Sand.faint(scheme))
                        .onTapGesture(perform: onMakeDefault)
                    Text(profile.name).font(.body.weight(.medium))
                    Spacer(minLength: 0)
                    if isDefault {
                        Text(L("default_profile"))
                            .font(.caption.weight(.semibold))
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Sand.primary(scheme))
                            .foregroundStyle(.white)
                            .clipShape(Capsule())
                    }
                    Button {
                        expanded.toggle()
                    } label: {
                        Image(systemName: expanded ? "chevron.up" : "chevron.down")
                            .foregroundStyle(Sand.faint(scheme))
                    }
                }

                if let facts {
                    MonoLine(
                        text: L(
                            "profile_details",
                            facts.peerCount,
                            facts.mtu.map(String.init) ?? "-",
                            facts.dnsServers.isEmpty ? "-" : facts.dnsServers.joined(separator: ", ")
                        ),
                        color: Sand.faint(scheme)
                    )
                    if !facts.routesEverything {
                        Text(L("profile_split_tunnel"))
                            .font(.footnote)
                            .foregroundStyle(Sand.danger)
                    }
                    if expanded {
                        Text(facts.summary())
                            .font(.footnote)
                            .foregroundStyle(Sand.onSurfaceVariant(scheme))
                        HStack {
                            if !isDefault {
                                HeaderAction(text: L("make_default"), action: onMakeDefault)
                            }
                            Spacer()
                            Button(L("delete"), role: .destructive, action: onDelete)
                                .font(.subheadline)
                        }
                    }
                }
            }
            .padding(Sand.Spec.cardPadding)
        }
    }
}

/// A saved page in a list. Shared by home and the bookmarks tab.
struct BookmarkRow: View {
    let bookmark: Bookmark
    let hasLogin: Bool
    var profileName: String?
    var trailing: AnyView?
    let onOpen: () -> Void

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        SandCard {
            HStack(spacing: 12) {
                Image(systemName: "star.fill").foregroundStyle(Sand.star)
                VStack(alignment: .leading, spacing: 2) {
                    Text(bookmark.displayName())
                        .font(.body.weight(.medium))
                        .lineLimit(1)
                    MonoLine(text: Bookmarks.shorten(bookmark.url), color: Sand.faint(scheme))
                    if let profileName {
                        HStack(spacing: 4) {
                            Image(systemName: "shield.fill").font(.system(size: 10))
                            Text(profileName).font(.caption)
                        }
                        .foregroundStyle(Sand.primary(scheme))
                    }
                }
                Spacer(minLength: 0)
                if hasLogin {
                    HStack(spacing: 5) {
                        Image(systemName: "key.fill").font(.caption)
                        Text(L("home_login_saved")).font(.caption)
                    }
                    .foregroundStyle(Sand.faint(scheme))
                }
                if let trailing { trailing } else {
                    Image(systemName: "chevron.right").foregroundStyle(Sand.faint(scheme))
                }
            }
            .padding(.horizontal, Sand.Spec.cardPadding)
            .padding(.vertical, 13)
            .contentShape(Rectangle())
            .onTapGesture(perform: onOpen)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isButton)
            .accessibilityHint(L("bookmark_open"))
        }
    }
}
