import SandGuardCore
import SwiftUI
import UIKit

/// Session defaults, the two autofill switches, the MTU override, the language,
/// and the log — the same five groups as SettingsTab.kt.
struct SettingsTab: View {
    @EnvironmentObject private var state: AppState
    @EnvironmentObject private var settings: SettingsStore
    @EnvironmentObject private var log: SessionLog
    @Environment(\.colorScheme) private var scheme

    @State private var customMtu = false
    @State private var mtuText = ""

    var body: some View {
        VStack(spacing: 0) {
            ScreenHeader(L("settings_title"))

            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    sessionDefaults
                    autofill
                    mtu
                    language
                    logSection
                }
                .padding(.horizontal, Sand.Spec.screenPadding)
                .padding(.vertical, 8)
            }
        }
        .background(Sand.background(scheme))
    }

    // MARK: session defaults

    private var sessionDefaults: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(L("settings_session_defaults"))
            SandCard {
                ToggleRow(
                    label: L("clear_on_exit"),
                    isOn: Binding(
                        get: { settings.clearBrowsingDataOnExit },
                        set: settings.setClearBrowsingDataOnExit
                    )
                )
                .padding(Sand.Spec.cardPadding)
            }
        }
    }

    // MARK: autofill

    private var autofill: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(L("logins_title"))
            SandCard {
                VStack(alignment: .leading, spacing: 16) {
                    ToggleRow(
                        label: L("autofill_sheet_label"),
                        help: L("autofill_sheet_help"),
                        isOn: Binding(
                            get: { settings.autofillSheetOnDetect },
                            set: settings.setAutofillSheetOnDetect
                        )
                    )
                    ToggleRow(
                        label: L("auto_submit_label"),
                        help: L("auto_submit_help"),
                        isOn: Binding(
                            get: { settings.autoSubmitAfterPick },
                            set: settings.setAutoSubmitAfterPick
                        )
                    )
                }
                .padding(Sand.Spec.cardPadding)
            }
        }
    }

    // MARK: MTU

    private var mtu: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(L("mtu_label"))
            SandCard {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 8) {
                        SandChip(text: L("mtu_auto"), selected: settings.tunnelMtu == nil) {
                            settings.setTunnelMtu(nil)
                        }
                        ForEach([1420, 1380, 1280], id: \.self) { value in
                            SandChip(text: L("mtu_value", value), selected: settings.tunnelMtu == value) {
                                settings.setTunnelMtu(value)
                            }
                        }
                    }
                    Text(L("mtu_help"))
                        .font(.footnote)
                        .foregroundStyle(Sand.faint(scheme))
                }
                .padding(Sand.Spec.cardPadding)
            }
        }
    }

    // MARK: language

    private var language: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(L("language_label"))
            SandCard {
                HStack(spacing: 8) {
                    SandChip(text: L("language_system"), selected: settings.language == nil) {
                        settings.setLanguage(nil)
                    }
                    SandChip(text: L("language_english"), selected: settings.language == "en") {
                        settings.setLanguage("en")
                    }
                    SandChip(text: L("language_korean"), selected: settings.language == "ko") {
                        settings.setLanguage("ko")
                    }
                }
                .padding(Sand.Spec.cardPadding)
            }
        }
    }

    // MARK: the log

    private var logSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionHeader(title: L("log_section")) {
                HStack(spacing: 14) {
                    HeaderAction(text: L("log_copy")) {
                        UIPasteboard.general.string = log.text
                        state.say(L("log_copied"))
                    }
                    HeaderAction(text: L("log_clear")) { log.clear() }
                }
            }
            SandCard {
                VStack(alignment: .leading, spacing: 8) {
                    ToggleRow(
                        label: L("verbose_log"),
                        isOn: Binding(get: { settings.verboseLog }, set: settings.setVerboseLog)
                    )
                    Divider().overlay(Sand.outline(scheme))
                    if log.lines.isEmpty {
                        Text(L("log_empty"))
                            .font(.footnote)
                            .foregroundStyle(Sand.faint(scheme))
                    } else {
                        ForEach(Array(log.lines.suffix(60).enumerated()), id: \.offset) { _, line in
                            MonoLine(text: line, color: Sand.onSurfaceVariant(scheme))
                        }
                    }
                }
                .padding(Sand.Spec.cardPadding)
            }
        }
    }
}
