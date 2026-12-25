import UIKit
import UniformTypeIdentifiers

final class ShareViewController: UIViewController {
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        extractSharedText { [weak self] text in
            DispatchQueue.main.async {
                guard let self else { return }
                if let text, let url = ShareTitleParser.deepLinkURL(for: text) {
                    self.openURL(url)
                }
                self.extensionContext?.completeRequest(returningItems: nil)
            }
        }
    }

    private func extractSharedText(completion: @escaping @Sendable (String?) -> Void) {
        guard let item = extensionContext?.inputItems.first as? NSExtensionItem,
              let providers = item.attachments, !providers.isEmpty else {
            completion(nil)
            return
        }

        for provider in providers {
            if provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
                provider.loadItem(forTypeIdentifier: UTType.plainText.identifier, options: nil) { item, _ in
                    completion(item as? String)
                }
                return
            }
            if provider.hasItemConformingToTypeIdentifier(UTType.url.identifier) {
                provider.loadItem(forTypeIdentifier: UTType.url.identifier, options: nil) { item, _ in
                    if let url = item as? URL {
                        completion(url.lastPathComponent.replacingOccurrences(of: "-", with: " "))
                    } else {
                        completion(nil)
                    }
                }
                return
            }
        }
        completion(nil)
    }

    private func openURL(_ url: URL) {
        var responder: UIResponder? = self
        let selector = sel_registerName("openURL:")
        while let current = responder {
            if current.responds(to: selector) {
                current.perform(selector, with: url)
                return
            }
            responder = current.next
        }
    }
}
