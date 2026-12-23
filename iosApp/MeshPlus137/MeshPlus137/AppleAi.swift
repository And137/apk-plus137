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

import Combine
import Foundation
import FoundationModels
import MeshPlus
import NaturalLanguage
import SwiftUI
import Translation

/// The Swift half of the shared code's `AppleAiBridge`: Apple's on-device Translation and Foundation Models, which have
/// no Objective-C API for Kotlin to call. Everything runs on the phone. The shared code calls in from any thread, and
/// the callbacks may answer on any thread.
nonisolated final class AppleAiService: NSObject, AppleAiBridge, @unchecked Sendable {
    static let shared = AppleAiService()

    /// Drives Apple's language download sheet, which only a SwiftUI view can show (see `TranslationPreparerModifier`).
    let preparer = TranslationPreparer()

    func translationSupported() -> Bool {
        if #available(iOS 26.0, *) { return true }
        return false
    }

    func translate(
        text: String,
        sourceTag: String?,
        targetTag: String,
        completion: @escaping (String, String?) -> Void
    ) {
        guard #available(iOS 26.0, *) else {
            completion("unavailable", "Translation needs iOS 26")
            return
        }
        Task.detached {
            let (code, value) = await Self.translate(text: text, sourceTag: sourceTag, targetTag: targetTag)
            completion(code, value)
        }
    }

    @available(iOS 26.0, *)
    private static func translate(text: String, sourceTag: String?, targetTag: String) async -> (String, String?) {
        let sourceId: String
        if let sourceTag {
            sourceId = sourceTag
        } else {
            let recognizer = NLLanguageRecognizer()
            recognizer.processString(text)
            guard let detected = recognizer.dominantLanguage, detected != .undetermined else {
                return ("unavailable", "Language not recognised")
            }
            sourceId = detected.rawValue
        }
        let source = Locale.Language(identifier: sourceId)
        let target = Locale.Language(identifier: targetTag)
        if source.languageCode == target.languageCode { return ("same", nil) }
        switch await LanguageAvailability().status(from: source, to: target) {
        case .installed:
            do {
                let session = TranslationSession(installedSource: source, target: target)
                return ("translated", try await session.translate(text).targetText)
            } catch {
                return ("unavailable", error.localizedDescription)
            }
        case .supported:
            return ("download", sourceId)
        case .unsupported:
            return ("unavailable", "Unsupported language pair \(sourceId) → \(targetTag)")
        @unknown default:
            return ("unavailable", nil)
        }
    }

    func prepareLanguages(sourceTag: String, targetTag: String, completion: @escaping (String?) -> Void) {
        guard #available(iOS 26.0, *) else {
            completion("Translation needs iOS 26")
            return
        }
        Task { @MainActor in
            preparer.start(source: sourceTag, target: targetTag, completion: completion)
        }
    }

    func modelAvailability() -> String {
        guard #available(iOS 26.0, *) else { return "Apple Intelligence needs iOS 26" }
        switch SystemLanguageModel.default.availability {
        case .available:
            return "available"
        case .unavailable(let reason):
            return String(describing: reason)
        }
    }

    func generate(
        instructions: String,
        prompt: String,
        temperature: Double,
        maxTokens: Int32,
        onPartial: @escaping (String) -> Void,
        completion: @escaping (String?, String?) -> Void
    ) -> any AppleAiTask {
        guard #available(iOS 26.0, *) else {
            completion(nil, "Apple Intelligence needs iOS 26")
            return GenerationTask(task: nil)
        }
        let task = Task.detached {
            do {
                let session = LanguageModelSession(instructions: instructions)
                let options = GenerationOptions(temperature: temperature, maximumResponseTokens: Int(maxTokens))
                var answer = ""
                for try await snapshot in session.streamResponse(to: prompt, options: options) {
                    answer = snapshot.content
                    onPartial(answer)
                }
                completion(answer, nil)
            } catch {
                completion(nil, String(describing: error))
            }
        }
        return GenerationTask(task: task)
    }
}

/// A generation the shared code can stop.
nonisolated final class GenerationTask: NSObject, AppleAiTask, @unchecked Sendable {
    private let task: Task<Void, Never>?

    init(task: Task<Void, Never>?) {
        self.task = task
    }

    func cancel() {
        task?.cancel()
    }
}

/// One request for Apple's language download sheet.
struct PrepareRequest: Equatable {
    let id = UUID()
    let source: String
    let target: String
}

/// The pending download request, watched by `TranslationPreparerModifier` on the app's root view.
final class TranslationPreparer: ObservableObject {
    @Published private(set) var request: PrepareRequest?
    private var completion: ((String?) -> Void)?

    // Made once by the nonisolated bridge; everything else runs on the main actor.
    nonisolated init() {}

    func start(source: String, target: String, completion: @escaping (String?) -> Void) {
        // A request still waiting is answered first, so no caller is left hanging.
        self.completion?("Superseded by another download request")
        self.completion = completion
        request = PrepareRequest(source: source, target: target)
    }

    func finish(_ error: String?) {
        let completion = self.completion
        self.completion = nil
        request = nil
        completion?(error)
    }
}

/// Hosts Apple's language download sheet: `translationTask` is the only way to ask the user to download languages.
struct TranslationPreparerModifier: ViewModifier {
    @ObservedObject var preparer: TranslationPreparer

    func body(content: Content) -> some View {
        if #available(iOS 26.0, *) {
            content.modifier(TranslationPreparerHost(preparer: preparer))
        } else {
            content
        }
    }
}

@available(iOS 26.0, *)
private struct TranslationPreparerHost: ViewModifier {
    @ObservedObject var preparer: TranslationPreparer
    @State private var configuration: TranslationSession.Configuration?

    func body(content: Content) -> some View {
        content
            .translationTask(configuration) { session in
                do {
                    try await session.prepareTranslation()
                    preparer.finish(nil)
                } catch {
                    preparer.finish(error.localizedDescription)
                }
            }
            .onChange(of: preparer.request) { _, request in
                guard let request else { return }
                let source = Locale.Language(identifier: request.source)
                let target = Locale.Language(identifier: request.target)
                if configuration?.source == source, configuration?.target == target {
                    // The same pair again: a new value would compare equal, so run the task once more instead.
                    configuration?.invalidate()
                } else {
                    configuration = TranslationSession.Configuration(source: source, target: target)
                }
            }
    }
}
