import AVFoundation
import SwiftUI
import UIKit

/// A live camera preview that reads one QR code with `AVCaptureMetadataOutput`
/// (mobile.md 5.3 item 1) and hands its text over once. The text is a secret (an invitation):
/// it is never logged and is not kept here after delivery.
///
/// Use only after `CameraPermission` is `.authorized`. `onCode` and `onFailure` are called on
/// the main thread.
struct QRScannerView: UIViewControllerRepresentable {
    var onCode: (String) -> Void
    var onFailure: (String) -> Void

    func makeUIViewController(context: Context) -> QRScannerController {
        let controller = QRScannerController()
        controller.onCode = onCode
        controller.onFailure = onFailure
        return controller
    }

    func updateUIViewController(_ controller: QRScannerController, context: Context) {
        controller.onCode = onCode
        controller.onFailure = onFailure
    }

    static func dismantleUIViewController(_ controller: QRScannerController, coordinator: ()) {
        controller.stop()
    }
}

/// The capture session behind `QRScannerView`. Session work (configure, start, stop) runs on
/// a private serial queue, as AVFoundation asks; metadata arrives on the main queue.
final class QRScannerController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {
    var onCode: ((String) -> Void)?
    var onFailure: ((String) -> Void)?

    private let session = AVCaptureSession()
    private let sessionQueue = DispatchQueue(label: "pair.camera.session")
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var configured = false
    private var delivered = false

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black
        view.isAccessibilityElement = true
        view.accessibilityLabel = "Camera view. Point it at the pairing code on your host."
        let layer = AVCaptureVideoPreviewLayer(session: session)
        layer.videoGravity = .resizeAspectFill
        view.layer.addSublayer(layer)
        previewLayer = layer
        sessionQueue.async { [weak self] in self?.configure() }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.frame = view.bounds
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        delivered = false
        start()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        stop()
    }

    func start() {
        sessionQueue.async { [session] in
            if !session.isRunning, !session.inputs.isEmpty { session.startRunning() }
        }
    }

    func stop() {
        sessionQueue.async { [session] in
            if session.isRunning { session.stopRunning() }
        }
    }

    /// On the session queue.
    private func configure() {
        guard !configured else { return }
        configured = true
        let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back)
            ?? AVCaptureDevice.default(for: .video)
        guard let device else {
            fail("This device has no camera. Paste the pairing link or type the short code instead.")
            return
        }
        let input: AVCaptureDeviceInput
        do {
            input = try AVCaptureDeviceInput(device: device)
        } catch {
            fail("The camera could not be opened. Paste the pairing link or type the short code instead.")
            return
        }
        let output = AVCaptureMetadataOutput()
        session.beginConfiguration()
        guard session.canAddInput(input), session.canAddOutput(output) else {
            session.commitConfiguration()
            fail("The camera could not be opened. Paste the pairing link or type the short code instead.")
            return
        }
        session.addInput(input)
        session.addOutput(output)
        // The available types are known only after the output joined the session.
        guard output.availableMetadataObjectTypes.contains(.qr) else {
            session.commitConfiguration()
            fail("This camera cannot read QR codes. Paste the pairing link or type the short code instead.")
            return
        }
        output.setMetadataObjectsDelegate(self, queue: .main)
        output.metadataObjectTypes = [.qr]
        session.commitConfiguration()
        session.startRunning()
    }

    private func fail(_ message: String) {
        DispatchQueue.main.async { [weak self] in self?.onFailure?(message) }
    }

    // MARK: AVCaptureMetadataOutputObjectsDelegate (main queue)

    func metadataOutput(_ output: AVCaptureMetadataOutput,
                        didOutput metadataObjects: [AVMetadataObject],
                        from connection: AVCaptureConnection) {
        guard !delivered else { return }
        for object in metadataObjects {
            guard let code = object as? AVMetadataMachineReadableCodeObject,
                  code.type == .qr, let text = code.stringValue, !text.isEmpty else { continue }
            delivered = true
            stop()
            UINotificationFeedbackGenerator().notificationOccurred(.success)
            onCode?(text)
            return
        }
    }
}
