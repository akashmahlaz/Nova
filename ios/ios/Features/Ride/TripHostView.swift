import SwiftUI

/// Live ride host. Shows the right ride screen for the ride's status (full screens come with the ride batch).
struct TripHostView: View {
    var rideId: String
    @State private var ride: Ride?

    var body: some View {
        VStack(spacing: 12) {
            if let ride {
                Text(ride.driver?.firstName.map { "\($0) is on the way" } ?? "Driver found").nova(24, .bold)
                if let plate = ride.driver?.vehicle?.plate { PlateChip(plate: plate) }
            } else {
                ProgressView()
            }
        }
        .novaScreen()
        .toolbar(.hidden, for: .tabBar)
        .task {
            while !Task.isCancelled {
                ride = try? await NovaAPI.ride(rideId)
                try? await Task.sleep(for: .seconds(4))
            }
        }
    }
}

/// No drivers answered (full screen comes with the error-states batch).
struct NoDriversView: View {
    var rideId: String
    @State private var booking = BookingModel.shared
    var body: some View {
        VStack(spacing: 16) {
            Text("No drivers right now").nova(24, .bold)
            Button("Try again") { booking.quote = nil; booking.path = [.options] }.buttonStyle(.novaPrimary).padding(.horizontal, 24)
        }
        .novaScreen()
        .toolbar(.hidden, for: .tabBar)
    }
}
