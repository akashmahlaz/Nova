import SwiftUI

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

/// The driver cancelled (full screen comes with the error-states batch).
struct DriverCancelledView: View {
    var ride: Ride
    @State private var booking = BookingModel.shared
    var body: some View {
        VStack(spacing: 16) {
            Text("\(ride.driverName) cancelled").nova(24, .bold)
            Button("Find another driver") { booking.quote = nil; booking.path = [.options] }.buttonStyle(.novaPrimary).padding(.horizontal, 24)
        }
        .novaScreen()
        .toolbar(.hidden, for: .tabBar)
    }
}
