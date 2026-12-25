import SwiftUI

@main
struct SmartSaverApp: App {
    @State private var appState = AppState()

    var body: some Scene {
        WindowGroup {
            MainTabView()
                .environment(appState)
                .tint(AppTheme.emerald)
                .task {
                    await appState.bootstrapBackend()
                }
                .onOpenURL { url in
                    appState.handleDeepLink(url)
                }
        }
    }
}
