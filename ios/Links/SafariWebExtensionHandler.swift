import SafariServices

/// Safari needs a class to talk to. Everything happens in content.js, so this has nothing to say.
final class SafariWebExtensionHandler: NSObject, NSExtensionRequestHandling {
    func beginRequest(with context: NSExtensionContext) {
        context.completeRequest(returningItems: nil)
    }
}
