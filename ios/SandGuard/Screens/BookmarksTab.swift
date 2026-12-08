import SandGuardCore
import SwiftUI

/// Saved pages: open one, or edit which tunnel and which storage rule it uses.
struct BookmarksTab: View {
    @EnvironmentObject private var state: AppState
    @EnvironmentObject private var settings: SettingsStore
    @EnvironmentObject private var profiles: ProfileStore
    @EnvironmentObject private var bookmarks: BookmarkStore
    @EnvironmentObject private var credentials: CredentialStore
    @Environment(\.colorScheme) private var scheme

    @State private var editing: Bookmark?
    @State private var pendingDelete: Bookmark?

    var body: some View {
        VStack(spacing: 0) {
            ScreenHeader(L("bookmarks_title"))

            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    if bookmarks.bookmarks.isEmpty {
                        Text(L("bookmarks_empty"))
                            .font(.subheadline)
                            .foregroundStyle(Sand.onSurfaceVariant(scheme))
                            .padding(.top, 24)
                    }
                    ForEach(bookmarks.bookmarks, id: \.id) { bookmark in
                        BookmarkRow(
                            bookmark: bookmark,
                            hasLogin: !credentials.candidatesFor(bookmark.url).isEmpty,
                            profileName: profiles.profiles.first { $0.id == bookmark.profileId }?.name
                        ) {
                            open(bookmark)
                        }
                        .contextMenu {
                            Button(L("bookmark_edit")) { editing = bookmark }
                            Button(L("delete"), role: .destructive) { pendingDelete = bookmark }
                        }
                    }
                    if !bookmarks.bookmarks.isEmpty {
                        Text(L("bookmarks_hint"))
                            .font(.footnote)
                            .foregroundStyle(Sand.faint(scheme))
                    }
                }
                .padding(.horizontal, Sand.Spec.screenPadding)
                .padding(.vertical, 8)
            }

            PrimaryButton(text: L("bookmark_add"), systemImage: "plus") {
                editing = Bookmark(id: "", title: "", url: "")
            }
            .padding(.horizontal, Sand.Spec.screenPadding)
            .padding(.vertical, 12)
        }
        .background(Sand.background(scheme))
        .sheet(item: Binding(get: { editing.map(EditableBookmark.init) }, set: { editing = $0?.bookmark })) { item in
            BookmarkEditor(bookmark: item.bookmark) { saved in
                bookmarks.upsert(saved)
                editing = nil
            } onCancel: {
                editing = nil
            }
        }
        .alert(
            L("bookmark_delete_title"),
            isPresented: Binding(get: { pendingDelete != nil }, set: { if !$0 { pendingDelete = nil } })
        ) {
            Button(L("delete"), role: .destructive) {
                pendingDelete.map { bookmarks.delete($0.id) }
                pendingDelete = nil
            }
            Button(L("cancel"), role: .cancel) { pendingDelete = nil }
        }
    }

    private func open(_ bookmark: Bookmark) {
        state.accept(url: bookmark.url, profileId: bookmark.profileId)
    }
}

/// Bookmark has no identity of its own for `sheet(item:)` to key on.
private struct EditableBookmark: Identifiable {
    let bookmark: Bookmark
    var id: String { bookmark.id.isEmpty ? "new" : bookmark.id }
    init(_ bookmark: Bookmark) { self.bookmark = bookmark }
}

/// Name, address, which profile, and what happens to what it stored.
private struct BookmarkEditor: View {
    let bookmark: Bookmark
    let onSave: (Bookmark) -> Void
    let onCancel: () -> Void

    @EnvironmentObject private var profiles: ProfileStore

    @State private var title: String
    @State private var url: String
    /// nil = follow the default profile.
    @State private var profileId: String?
    /// nil = follow the app default.
    @State private var clearOnExit: Bool?

    init(bookmark: Bookmark, onSave: @escaping (Bookmark) -> Void, onCancel: @escaping () -> Void) {
        self.bookmark = bookmark
        self.onSave = onSave
        self.onCancel = onCancel
        _title = State(initialValue: bookmark.title)
        _url = State(initialValue: bookmark.url)
        _profileId = State(initialValue: bookmark.profileId)
        _clearOnExit = State(initialValue: bookmark.clearOnExit)
    }

    private var isUsable: Bool { Bookmarks.isUsable(url) }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(L("bookmark_name"), text: $title)
                    TextField(L("bookmark_url"), text: $url)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                } footer: {
                    if !url.isEmpty && !isUsable {
                        Text(L("url_invalid")).foregroundStyle(Sand.danger)
                    }
                }

                Section {
                    Picker(L("bookmark_profile"), selection: $profileId) {
                        Text(L("bookmark_profile_default")).tag(String?.none)
                        ForEach(profiles.profiles) { profile in
                            Text(profile.name).tag(String?.some(profile.id))
                        }
                    }
                } footer: {
                    Text(L("bookmark_profile_help"))
                }

                Section {
                    Picker(L("bookmark_clear"), selection: $clearOnExit) {
                        Text(L("bookmark_clear_default")).tag(Bool?.none)
                        Text(L("bookmark_clear_yes")).tag(Bool?.some(true))
                        Text(L("bookmark_clear_no")).tag(Bool?.some(false))
                    }
                } footer: {
                    Text(L("bookmark_clear_help"))
                }
            }
            .navigationTitle(bookmark.id.isEmpty ? L("bookmark_add") : L("login_edit"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(L("cancel"), action: onCancel)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(L("save")) {
                        onSave(
                            Bookmark(
                                id: bookmark.id,
                                title: title.trimmingCharacters(in: .whitespaces),
                                url: url,
                                addedAt: bookmark.addedAt,
                                lastUsedAt: bookmark.lastUsedAt,
                                profileId: profileId,
                                clearOnExit: clearOnExit
                            )
                        )
                    }
                    .disabled(!isUsable)
                }
            }
        }
    }
}
