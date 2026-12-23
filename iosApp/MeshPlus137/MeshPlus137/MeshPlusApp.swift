/*
 * Copyright (c) 2026 Meshtastic LLC
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

import MeshPlus
import SwiftUI

/// SwiftUI shell for Mesh+ 137. The whole UI is the shared Compose Multiplatform app from the `:iosApp` Gradle module.
@main
struct MeshPlusApp: App {
    init() {
        // iOS accepts background task registrations only before launch finishes.
        MainViewControllerKt.registerBackgroundRefresh()
        // Apple's on-device translation and language model, for the shared code's AI features.
        AppleAiBridgeKt.registerAppleAi(bridge: AppleAiService.shared)
        // The nodes' 3D device models, drawn by RealityKit; before iOS 18 no node offers one.
        if #available(iOS 18.0, *) {
            DeviceModelBridgeKt.registerDeviceModelRenderer(renderer: DeviceModelService.shared)
        }
    }

    var body: some Scene {
        WindowGroup {
            ComposeView()
                // Compose lays out against the safe area itself (WindowInsets), so give it the whole screen.
                .ignoresSafeArea()
                // Apple's language download sheet needs a SwiftUI view to show from.
                .modifier(TranslationPreparerModifier(preparer: AppleAiService.shared.preparer))
        }
    }
}

/// Hosts the Compose `UIViewController` exported by the `MeshPlus` framework.
struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
