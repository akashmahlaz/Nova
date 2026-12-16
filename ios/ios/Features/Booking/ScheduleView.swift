import SwiftUI
import UserNotifications

/// Pick a pickup time (canvas: Schedule).
struct ScheduleView: View {
    enum Mode {
        /// From Home: only sets the time, the rider then picks a destination.
        case planAhead
        /// From ride options: sets the time and books.
        case booking
    }
    var mode: Mode
    /// A scheduled ride this booking replaces (Activity → Edit → Change time). Cancelled once the new one is booked.
    var replacing: String? = nil
    var onDone: () -> Void

    @Environment(AppModel.self) private var app
    @State private var booking = BookingModel.shared
    @State private var day = 0
    @State private var hour = 7
    @State private var minute = 0
    @State private var pm = false
    @State private var working = false

    private static let days = 31

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Grabber().frame(maxWidth: .infinity)
            HStack {
                Button(action: onDone) {
                    Image(systemName: "xmark").font(.system(size: 16, weight: .semibold)).foregroundStyle(.black)
                        .frame(width: 44, height: 44).background(Circle().fill(Nova.fill))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
                Spacer()
                Text("Schedule a ride").nova(17, .semibold)
                Spacer()
                if booking.scheduledAt != nil && mode == .planAhead {
                    Button("Now") { booking.scheduledAt = nil; onDone() }
                        .font(.system(size: 15, weight: .semibold)).foregroundStyle(Nova.cobalt).frame(width: 44)
                } else {
                    Color.clear.frame(width: 44, height: 44)
                }
            }

            wheels

            VStack(alignment: .leading, spacing: 10) {
                infoRow("clock", Text("Pickup between \(window)").bold())
                if let arrive = arrival {
                    infoRow("arrow.up.right", Text("Lands you at \(booking.dropoff?.name ?? "your stop") by about \(arrive)"))
                }
                infoRow("bell", Text("We remind you 30 minutes before"))
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(Nova.field))

            Text(tooSoon ? "Pick a time at least 15 minutes from now." : "You can change your plans in Activity. Cancelling is free until a driver is on the way.")
                .nova(13, line: 18)
                .foregroundStyle(tooSoon ? Nova.red : Nova.secondary)

            ErrorText(message: booking.error)

            Button(action: confirm) {
                if working { ProgressView().tint(.white) } else { Text("Schedule for \(chosen.formatted(date: .omitted, time: .shortened))") }
            }
            .buttonStyle(.novaPrimary)
            .disabled(tooSoon || working)
        }
        .padding(.horizontal, 20)
        .padding(.top, 8)
        .padding(.bottom, 28)
        .presentationDetents([.height(mode == .booking && arrival != nil ? 600 : 570)])
        .presentationBackground(.white)
        .presentationCornerRadius(38)
        .onAppear(perform: preset)
    }

    // MARK: Wheels

    private var wheels: some View {
        HStack(spacing: 4) {
            Picker("Day", selection: $day) {
                ForEach(0..<Self.days, id: \.self) { i in Text(dayLabel(i)).tag(i) }
            }
            .frame(width: 120)
            Picker("Hour", selection: $hour) {
                ForEach(1...12, id: \.self) { h in Text("\(h)").tag(h) }
            }
            .frame(width: 50)
            Picker("Minute", selection: $minute) {
                ForEach(Array(stride(from: 0, to: 60, by: 10)), id: \.self) { m in Text(String(format: "%02d", m)).tag(m) }
            }
            .frame(width: 50)
            Picker("AM or PM", selection: $pm) {
                Text("AM").tag(false)
                Text("PM").tag(true)
            }
            .frame(width: 50)
        }
        .pickerStyle(.wheel)
        .frame(height: 180)
        .frame(maxWidth: .infinity)
        .clipped()
    }

    private func dayLabel(_ i: Int) -> String {
        if i == 0 { return "Today" }
        let d = Calendar.current.date(byAdding: .day, value: i, to: .now)!
        return d.formatted(.dateTime.weekday(.abbreviated).day())
    }

    private func infoRow(_ icon: String, _ text: Text) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon).font(.system(size: 17, weight: .medium)).foregroundStyle(Nova.cobalt).frame(width: 20)
            text.font(.system(size: 15)).tracking(-0.2)
        }
    }

    // MARK: Time

    private var chosen: Date {
        let cal = Calendar.current
        let base = cal.startOfDay(for: cal.date(byAdding: .day, value: day, to: .now)!)
        let h24 = (hour % 12) + (pm ? 12 : 0)
        return cal.date(bySettingHour: h24, minute: minute, second: 0, of: base) ?? base
    }

    private var tooSoon: Bool { chosen < .now.addingTimeInterval(15 * 60) }

    private var window: String {
        let end = chosen.addingTimeInterval(600)
        let f = Date.FormatStyle(date: .omitted, time: .shortened)
        let start = chosen.formatted(.dateTime.hour(.defaultDigits(amPM: .omitted)).minute())
        return "\(start) and \(end.formatted(f))"
    }

    private var arrival: String? {
        guard let s = booking.quote?.durationSeconds, booking.dropoff != nil else { return nil }
        return chosen.addingTimeInterval(TimeInterval(s + 600)).formatted(date: .omitted, time: .shortened)
    }

    /// Starts on the existing choice, or the next 10-minute slot at least 30 minutes out.
    private func preset() {
        let cal = Calendar.current
        var start = booking.scheduledAt ?? Date.now.addingTimeInterval(30 * 60)
        let m = cal.component(.minute, from: start)
        if m % 10 != 0 { start = start.addingTimeInterval(TimeInterval((10 - m % 10) * 60)) }
        day = max(0, min(Self.days - 1, cal.dateComponents([.day], from: cal.startOfDay(for: .now), to: cal.startOfDay(for: start)).day ?? 0))
        let h = cal.component(.hour, from: start)
        pm = h >= 12
        hour = h % 12 == 0 ? 12 : h % 12
        minute = (cal.component(.minute, from: start) / 10) * 10
    }

    private func confirm() {
        booking.scheduledAt = chosen
        guard mode == .booking else { onDone(); return }
        working = true
        Task {
            defer { working = false }
            guard let ride = await booking.request() else { return }
            ScheduleReminder.schedule(for: ride)
            if let replacing {
                _ = try? await NovaAPI.cancel(replacing, reason: "Rescheduled by rider")
                ScheduleReminder.cancel(for: replacing)
            }
            onDone()
            booking.reset()
            app.tab = .activity
        }
    }
}

/// Local reminder 30 minutes before a scheduled pickup.
enum ScheduleReminder {
    static func schedule(for ride: Ride) {
        guard let at = ride.scheduledAt?.addingTimeInterval(-30 * 60), at > .now else { return }
        let content = UNMutableNotificationContent()
        content.title = "Your Nova ride is in 30 minutes"
        content.body = "Pickup at \(ride.pickup.name ?? "your pickup") at \(ride.scheduledAt!.formatted(date: .omitted, time: .shortened))."
        content.sound = .default
        content.interruptionLevel = .timeSensitive
        let comps = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute], from: at)
        let request = UNNotificationRequest(identifier: "ride-\(ride.id)-reminder", content: content,
                                            trigger: UNCalendarNotificationTrigger(dateMatching: comps, repeats: false))
        UNUserNotificationCenter.current().add(request)
    }

    static func cancel(for rideId: String) {
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: ["ride-\(rideId)-reminder"])
    }
}
