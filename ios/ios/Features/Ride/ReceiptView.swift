import CoreLocation
import MessageUI
import SwiftUI
import UIKit

/// Tax invoice for a finished ride (canvas: Receipt).
struct ReceiptView: View {
    var rideId: String

    @Environment(AppModel.self) private var app
    @Environment(\.routeNav) private var nav
    @Environment(\.dismiss) private var dismiss
    @State private var ride: Ride?
    @State private var error: String?
    @State private var pdf: URL?
    @State private var mailing = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                GreyPageHeader(onBack: { dismiss() }, trailing: AnyView(shareButton))
                if let ride {
                    content(ride)
                } else if let error {
                    ErrorText(message: error)
                    Button("Try again") { Task { await load() } }.buttonStyle(.novaGray)
                } else {
                    ProgressView().frame(maxWidth: .infinity, minHeight: 300)
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 2)
            .padding(.bottom, 32)
        }
        .novaScreen(Nova.groupedBackground)
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden()
        .task { await load() }
        .sheet(isPresented: $mailing) {
            if let pdf, let ride {
                MailComposer(to: app.session.user?.email, subject: "Nova tax invoice, \(ReceiptText.day(ride))",
                             body: "Your Nova receipt is attached.", attachment: pdf) { mailing = false }
                    .ignoresSafeArea()
            }
        }
    }

    @ViewBuilder private var shareButton: some View {
        if let pdf {
            ShareLink(item: pdf) {
                Image(systemName: "square.and.arrow.up").font(.system(size: 18, weight: .semibold)).foregroundStyle(.black)
                    .frame(width: 44, height: 44)
                    .background(Circle().fill(.white))
            }
            .accessibilityLabel("Share receipt")
        } else {
            Color.clear.frame(width: 44, height: 44)
        }
    }

    private func content(_ ride: Ride) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 0) {
                Text("Tax invoice").nova(30, .heavy, tracking: -0.6)
                Text(ReceiptText.when(ride)).nova(15).foregroundStyle(Nova.secondary)
            }
            RouteMapCard(ride: ride, height: 190)
            ReceiptLines(ride: ride)
            HStack(spacing: 8) {
                Button {
                    if MFMailComposeViewController.canSendMail() { mailing = true }
                } label: {
                    IconLabel(title: "Email PDF", systemImage: "doc")
                }
                .buttonStyle(WhitePillStyle())
                .disabled(pdf == nil)
                .opacity(MFMailComposeViewController.canSendMail() ? 1 : 0.5)
                Button { nav.push(.fareReview(ride.id)) } label: {
                    IconLabel(title: "Question a fare", systemImage: "questionmark")
                }
                .buttonStyle(WhitePillStyle())
            }
        }
    }

    private func load() async {
        error = nil
        do {
            let r = try await NovaAPI.ride(rideId)
            ride = r
            pdf = ReceiptPDF.make(r)
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// Totals and details, shared by the screen and the PDF.
struct ReceiptLines: View {
    var ride: Ride
    var body: some View {
        let tip = TipMemory.tip(for: ride.id) ?? 0
        let total = ride.totalCents + tip
        VStack(spacing: 14) {
            VStack(spacing: 0) {
                ValueLine(label: "Nova fare", value: ride.totalCents.dollars)
                if (ride.waitFeeCents ?? 0) > 0 {
                    ValueLine(label: "Includes waiting time", value: (ride.waitFeeCents ?? 0).dollars, size: 13, color: Nova.secondary)
                }
                if tip > 0 { ValueLine(label: "Tip for \(ride.driverName)", value: tip.dollars) }
                Rectangle().fill(Nova.separator).frame(height: 0.5).padding(.vertical, 6)
                ValueLine(label: "Total (\(ride.currency?.uppercased() ?? "NZD"))", value: total.dollars, size: 17, weight: .bold)
                ValueLine(label: "Includes GST (15%)", value: Ride.gst(of: ride.totalCents).dollars, size: 13, color: Nova.secondary)
                if let name = NovaCompany.legalName, let gst = NovaCompany.gstNumber {
                    ValueLine(label: "\(name) · GST \(gst)", value: "", size: 13, color: Nova.secondary)
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))

            VStack(spacing: 0) {
                ValueLine(label: "Paid with", value: ride.paymentText)
                if let m = ride.distanceMeters { ValueLine(label: "Distance", value: Double(m).distanceText) }
                ValueLine(label: "Driver", value: [ride.driver?.firstName, ride.plate.isEmpty ? nil : ride.plate].compactMap { $0 }.joined(separator: " · "))
            }
            .padding(.horizontal, 16).padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
        }
    }
}

enum ReceiptText {
    static func day(_ ride: Ride) -> String {
        let d = ride.startedAt ?? ride.endedAt ?? ride.createdAt ?? .now
        return d.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated).year())
    }
    static func when(_ ride: Ride) -> String {
        guard let s = ride.startedAt else { return day(ride) }
        let start = s.formatted(date: .omitted, time: .shortened)
        guard let e = ride.endedAt else { return "\(day(ride)) · \(start)" }
        let bare = s.formatted(.dateTime.hour(.defaultDigits(amPM: .omitted)).minute())
        return "\(day(ride)) · \(bare) to \(e.clock)"
    }
}

/// Renders the receipt to a one-page PDF in the temporary folder.
enum ReceiptPDF {
    static func make(_ ride: Ride) -> URL? {
        let page = VStack(alignment: .leading, spacing: 14) {
            Text("Nova").font(.system(size: 22, weight: .heavy)).foregroundStyle(Nova.cobalt)
            VStack(alignment: .leading, spacing: 0) {
                Text("Tax invoice").font(.system(size: 30, weight: .heavy))
                Text(ReceiptText.when(ride)).font(.system(size: 15)).foregroundStyle(Nova.secondary)
                Text("\(ride.pickupTitle) to \(ride.dropoffTitle)").font(.system(size: 15)).foregroundStyle(Nova.secondary)
            }
            ReceiptLines(ride: ride)
            Text("Ride \(ride.id)").font(.system(size: 11)).foregroundStyle(Nova.secondary)
        }
        .padding(32)
        .frame(width: 595, alignment: .topLeading)
        .background(Nova.groupedBackground)

        let renderer = ImageRenderer(content: page)
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("Nova receipt \(ride.id.prefix(8)).pdf")
        var ok = false
        renderer.render { size, draw in
            var box = CGRect(origin: .zero, size: CGSize(width: 595, height: max(842, size.height)))
            guard let ctx = CGContext(url as CFURL, mediaBox: &box, nil) else { return }
            ctx.beginPDFPage(nil)
            ctx.translateBy(x: 0, y: box.height - size.height)
            draw(ctx)
            ctx.endPDFPage()
            ctx.closePDF()
            ok = true
        }
        return ok ? url : nil
    }
}

struct WhitePillStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 17, weight: .semibold))
            .foregroundStyle(.black)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(Capsule().fill(.white))
            .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

/// Mail compose sheet with one attachment. The rider presses Send themselves.
struct MailComposer: UIViewControllerRepresentable {
    var to: String?
    var subject: String
    var body: String
    var attachment: URL
    var onFinish: () -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onFinish: onFinish) }

    func makeUIViewController(context: Context) -> MFMailComposeViewController {
        let vc = MFMailComposeViewController()
        if let to { vc.setToRecipients([to]) }
        vc.setSubject(subject)
        vc.setMessageBody(body, isHTML: false)
        if let data = try? Data(contentsOf: attachment) {
            vc.addAttachmentData(data, mimeType: "application/pdf", fileName: attachment.lastPathComponent)
        }
        vc.mailComposeDelegate = context.coordinator
        return vc
    }

    func updateUIViewController(_ vc: MFMailComposeViewController, context: Context) {}

    final class Coordinator: NSObject, MFMailComposeViewControllerDelegate {
        let onFinish: () -> Void
        init(onFinish: @escaping () -> Void) { self.onFinish = onFinish }
        nonisolated func mailComposeController(_ controller: MFMailComposeViewController, didFinishWith result: MFMailComposeResult, error: Error?) {
            Task { @MainActor in self.onFinish() }
        }
    }
}
