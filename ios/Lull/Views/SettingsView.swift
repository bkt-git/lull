import SwiftUI

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var asksToSignOut = false
    @State private var hasCopied = false

    var body: some View {
        @Bindable var model = model
        NavigationStack {
            Form {
                Section("Keep out") {
                    Toggle("Ads", isOn: $model.settings.hideAds)
                    Toggle("Reels and Shorts", isOn: $model.settings.hideShortVideo)
                    Toggle("Suggested posts", isOn: $model.settings.hideSuggested)
                    Toggle("Comments", isOn: $model.settings.hideComments)
                }
                Section {
                    Toggle("AI-made posts", isOn: $model.settings.hideAi)
                    if model.settings.hideAi {
                        Picker("How careful", selection: $model.settings.aiStrictness) {
                            ForEach(Strictness.allCases) { Text($0.name).tag($0) }
                        }
                        .pickerStyle(.segmented)
                    }
                } header: {
                    Text("AI")
                } footer: {
                    Text(strictnessNote)
                }
                Section("Instagram") {
                    Toggle("Messages only", isOn: $model.settings.messagesOnly)
                    Toggle("Hide the Explore grid", isOn: $model.settings.hideExplore)
                    Toggle("Hide stories", isOn: $model.settings.hideStories)
                }
                Section("YouTube") {
                    Toggle("Start on subscriptions", isOn: $model.settings.subscriptionsFirst)
                    Toggle("Hide related videos", isOn: $model.settings.hideRelated)
                    Toggle("Keep playing in the background", isOn: $model.settings.backgroundPlay)
                }
                Section {
                    Toggle("Skip sponsors", isOn: $model.settings.skipSponsors)
                    Toggle("Skip self-promotion", isOn: $model.settings.skipSelfPromo)
                } footer: {
                    Text("The times come from people who use [SponsorBlock](https://sponsor.ajay.app). Lull sends a small fragment of the video’s fingerprint, never the video itself.")
                }
                Section("Your time") {
                    Picker("Daily limit", selection: $model.dailyLimit) {
                        Text("None").tag(0)
                        ForEach([15, 30, 45, 60, 90, 120], id: \.self) { Text("\($0) min").tag($0) }
                    }
                    Toggle("Black and white pages", isOn: $model.settings.grayscale)
                }
                Section {
                    Text("In iPhone Settings, go to Apps, Safari, Extensions, Lull. Turn it on and allow both sites. Then a YouTube link in WhatsApp opens here.")
                        .font(.callout)
                } header: {
                    Text("Links from other apps")
                } footer: {
                    Text("Only works while the YouTube and Instagram apps are not installed. Otherwise, copy the link and open Lull.")
                }
                Section {
                    ForEach(Site.allCases) { site in
                        Button("Copy report for \(site.name)") {
                            Task {
                                guard let outline = await model.sessions[site]?.outline() else { return }
                                UIPasteboard.general.string = outline
                                hasCopied = true
                            }
                        }
                        .disabled(model.sessions[site] == nil)
                    }
                } header: {
                    Text("Something slipped through?")
                } footer: {
                    Text(hasCopied ? "Copied. Paste it into your chat with whoever fixes Lull." : "Leave the page as it is, go home and copy a report. It describes the page’s structure, without words, names or pictures.")
                }
                Section {
                    Button {
                        Task { await model.checkForUpdates(now: true) }
                    } label: {
                        HStack {
                            Text("Check for updates")
                            Spacer()
                            if model.isChecking { ProgressView() }
                        }
                    }
                    .disabled(model.isChecking)
                    Link("Add Lull to AltStore", destination: Updates.sourcePage)
                } header: {
                    Text("Updates")
                } footer: {
                    Text("Lull \(Updates.current), filters \(model.filtersVersion). New filters arrive by themselves. New versions of the app come through AltStore.")
                }
                Section {
                    Button("Sign out of both sites", role: .destructive) { asksToSignOut = true }
                } footer: {
                    Text("Lull has no account and no server. Your sign-ins, times and counts stay on this iPhone.")
                }
            }
            .animation(.glide, value: model.settings.hideAi)
            .navigationTitle("Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
            .confirmationDialog("Sign out of Instagram and YouTube?", isPresented: $asksToSignOut, titleVisibility: .visible) {
                Button("Sign out", role: .destructive) {
                    Task {
                        await model.signOutEverywhere()
                        dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationCornerRadius(34)
    }

    private var strictnessNote: String {
        guard model.settings.hideAi else { return "AI-made posts are shown like any other." }
        return switch model.settings.aiStrictness {
        case .labelled: "Hides posts that Instagram itself marks as AI."
        case .balanced: "Also collapses posts whose caption or title says they’re AI-made. Tap one to show it."
        case .strict: "Also collapses posts that only mention an AI tool. Expect some mistakes."
        }
    }
}
