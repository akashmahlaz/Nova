import CoreLocation
import MapKit
import MessageUI
import SwiftUI
import UIKit

/// Send the live trip link to trusted contacts (canvas: ShareTrip).
struct ShareTripSheet: View {
    var ride: Ride
    var etaText: String?
    var onClose: () -> Void

    @Environment(AppModel.self) private var app
    @State private var contacts: [EmergencyContact] = []
    @State private var selected: Set<String> = Set(Preferences.shareContactIds)
    @State private var afterNine = Preferences.shareAfterNine
    @State private var loaded = false
    @State private var composing = false

    private static let avatarColors: [(Color, Color)] = [
        (Color(hex: 0xB7F1CC), Color(hex: 0x0B4D27)),
        (Color(hex: 0xFFE7B3), Color(hex: 0x6B4A00)),
        (Color(hex: 0xE9EBFF), Color(hex: 0x0A1A7A)),
        (Color(hex: 0xFFE3D3), Color(hex: 0x7A2E0C)),
    ]

    var body: some View {
        GreySheet {
            HStack {
                Button("Cancel", action: onClose).font(.system(size: 17)).foregroundStyle(Nova.cobalt)
                Spacer()
                Text("Share your trip").nova(17, .semibold)
                Spacer()
                Color.clear.frame(width: 52, height: 1)
            }

            VStack(alignment: .leading, spacing: 0) {
                miniMap.frame(height: 96).clipped()
                VStack(alignment: .leading, spacing: 0) {
                    Text("\(riderName)'s trip to \(ride.dropoffTitle)").nova(15, .semibold).lineLimit(1)
                    Text(liveLine).nova(13).foregroundStyle(Nova.secondary)
                }
                .padding(.horizontal, 16).padding(.vertical, 12)
            }
            .background(Color.white)
            .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))

            if !contacts.isEmpty {
                VStack(spacing: 0) {
                    ForEach(Array(contacts.enumerated()), id: \.element.id) { i, c in
                        contactRow(c, colors: Self.avatarColors[i % Self.avatarColors.count])
                    }
                }
                .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
            } else if loaded {
                Text("Add trusted contacts in Account to share with one tap. You can still send the link to anyone.")
                    .nova(14, line: 19).foregroundStyle(Nova.secondary)
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))
            }

            SheetRow(systemImage: "clock", title: "Share every ride after 9 PM", divider: false, minHeight: 52) {
                CanvasToggle(isOn: $afterNine, label: "Share every ride after 9 PM")
            }
            .background(RoundedRectangle(cornerRadius: 22, style: .continuous).fill(.white))

            shareButton
        }
        .onChange(of: afterNine) { _, on in Preferences.shareAfterNine = on }
        .onChange(of: selected) { _, s in Preferences.shareContactIds = Array(s) }
        .task { await load() }
        .sheet(isPresented: $composing) {
            MessageComposer(recipients: chosen.map(\.phone), body: messageBody) { sent in
                composing = false
                if sent {
                    TripShareMemory.sharedWith[ride.id] = chosen.map(\.name)
                    onClose()
                }
            }
            .ignoresSafeArea()
        }
    }

    private var riderName: String { app.session.user?.firstName ?? "Your" }

    private var liveLine: String {
        var parts = ["Live until arrival"]
        if let etaText { parts.append("ETA \(etaText)") }
        if !ride.plate.isEmpty { parts.append(ride.plate) }
        return parts.joined(separator: " · ")
    }

    private var chosen: [EmergencyContact] { contacts.filter { selected.contains($0.id) } }

    private var link: URL? { ride.trackUrl.flatMap(URL.init(string:)) }

    private var messageBody: String {
        var s = "I'm on a Nova ride to \(ride.dropoffTitle)"
        if !ride.plate.isEmpty { s += " in \(ride.carDescription.isEmpty ? "car" : ride.carDescription) \(ride.plate)" }
        s += ". Follow my trip live: "
        s += link?.absoluteString ?? ""
        return s
    }

    @ViewBuilder private var shareButton: some View {
        if !chosen.isEmpty, MFMessageComposeViewController.canSendText() {
            Button(chosen.count == 1 ? "Share with \(chosen[0].name)" : "Share with \(chosen.count) people") { composing = true }
                .buttonStyle(.novaPrimary)
        } else if let link {
            ShareLink(item: link, message: Text(messageBody)) {
                Text(chosen.count == 1 ? "Share with \(chosen[0].name)" : "Share trip link")
            }
            .buttonStyle(.novaPrimary)
        } else {
            Button("Share trip link") {}.buttonStyle(.novaPrimary).disabled(true)
        }
    }

    private func contactRow(_ c: EmergencyContact, colors: (Color, Color)) -> some View {
        let on = selected.contains(c.id)
        return Button {
            if on { selected.remove(c.id) } else { selected.insert(c.id) }
        } label: {
            HStack(spacing: 12) {
                Text(String(c.name.prefix(1)).uppercased())
                    .font(.system(size: 16, weight: .bold)).foregroundStyle(colors.1)
                    .frame(width: 40, height: 40).background(Circle().fill(colors.0))
                VStack(alignment: .leading, spacing: 0) {
                    Text(c.name).nova(17)
                    Text(c.relationship?.capitalized ?? "Trusted contact").nova(13).foregroundStyle(Nova.secondary)
                }
                Spacer()
                if on {
                    Image(systemName: "checkmark").font(.system(size: 13, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 26, height: 26).background(Circle().fill(Nova.cobalt))
                } else {
                    Circle().stroke(Color(hex: 0xC7C7CC), lineWidth: 2).frame(width: 22, height: 22).frame(width: 26, height: 26)
                }
            }
            .foregroundStyle(.black)
            .padding(.horizontal, 16).padding(.vertical, 8)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    private var miniMap: some View {
        let route = Polyline.decode(ride.polyline)
        let coords = route.count > 1 ? route : [ride.pickupCoordinate, ride.dropoffCoordinate]
        let region = MKCoordinateRegion.fitting(coords, padding: 1.4)
        return Map(initialPosition: region.map { MapCameraPosition.region($0) } ?? MapCameraPosition.automatic, interactionModes: []) {
            if route.count > 1 {
                MapPolyline(coordinates: route).stroke(Nova.cobalt, style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
            }
            Annotation("Drop-off", coordinate: ride.dropoffCoordinate, anchor: .center) {
                RoundedRectangle(cornerRadius: 3).fill(.black).frame(width: 12, height: 12)
                    .overlay(RoundedRectangle(cornerRadius: 3).stroke(.white, lineWidth: 3))
            }
            .annotationTitles(.hidden)
        }
        .mapStyle(.nova)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private func load() async {
        defer { loaded = true }
        guard let list = try? await NovaAPI.emergencyContacts() else { return }
        contacts = list
        let known = Set(list.map(\.id))
        selected = selected.intersection(known)
        if selected.isEmpty, let first = list.first { selected = [first.id] }
    }
}

/// Messages compose sheet, prefilled. The rider presses Send themselves.
struct MessageComposer: UIViewControllerRepresentable {
    var recipients: [String]
    var body: String
    var onFinish: (Bool) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onFinish: onFinish) }

    func makeUIViewController(context: Context) -> MFMessageComposeViewController {
        let vc = MFMessageComposeViewController()
        vc.recipients = recipients
        vc.body = body
        vc.messageComposeDelegate = context.coordinator
        return vc
    }

    func updateUIViewController(_ vc: MFMessageComposeViewController, context: Context) {}

    final class Coordinator: NSObject, MFMessageComposeViewControllerDelegate {
        let onFinish: (Bool) -> Void
        init(onFinish: @escaping (Bool) -> Void) { self.onFinish = onFinish }
        nonisolated func messageComposeViewController(_ controller: MFMessageComposeViewController, didFinishWith result: MessageComposeResult) {
            let sent = result == .sent
            Task { @MainActor in self.onFinish(sent) }
        }
    }
}
