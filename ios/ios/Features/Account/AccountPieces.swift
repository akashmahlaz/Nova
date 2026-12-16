import SwiftUI

/// Screens pushed on the Account and Activity tabs.
enum AccountRoute: Hashable {
    case wallet, places, contacts, settings, help, profile, deleteAccount, safety, ridePreferences
}

/// Grey page with a white back button and centred title (canvas: Wallet, Places, Settings…).
struct AccountPage<Content: View>: View {
    var title: String
    var trailing: AnyView?
    @ViewBuilder var content: Content
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                GreyPageHeader(title: title, onBack: { dismiss() }, trailing: trailing)
                content
            }
            .padding(.horizontal, 16)
            .padding(.top, 2)
            .padding(.bottom, 40)
        }
        .scrollIndicators(.hidden)
        .novaScreen(Nova.groupedBackground)
        .navigationBarBackButtonHidden()
    }
}

/// Large-title tab page (canvas: Account, Activity).
struct TabPage<Content: View>: View {
    var title: String
    @ViewBuilder var content: Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(title).nova(34, .heavy, line: 41, tracking: -0.8).padding(.horizontal, 4)
                content
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 110)
        }
        .scrollIndicators(.hidden)
        .novaScreen(Nova.groupedBackground)
    }
}

/// White rounded group of rows.
struct GroupCard<Content: View>: View {
    var radius: CGFloat = 22
    @ViewBuilder var content: Content
    var body: some View {
        VStack(spacing: 0) { content }
            .background(.white)
            .clipShape(RoundedRectangle(cornerRadius: radius, style: .continuous))
    }
}

/// Small grey caps label above a group ("PAYMENT METHODS").
struct GroupCaption: View {
    var text: String
    var body: some View {
        Text(text.uppercased()).nova(13, .semibold, tracking: 0.2).foregroundStyle(Nova.secondary)
            .padding(.horizontal, 4)
            .accessibilityAddTraits(.isHeader)
    }
}

/// Grey footnote under a group.
struct GroupFootnote: View {
    var text: String
    var centered = false
    var body: some View {
        Text(text).nova(13, line: 18).foregroundStyle(Nova.secondary)
            .multilineTextAlignment(centered ? .center : .leading)
            .frame(maxWidth: .infinity, alignment: centered ? .center : .leading)
            .padding(.horizontal, centered ? 0 : 8)
    }
}

/// Grey-tiled list row used across Account (rgba(120,120,128,.12) tile, black glyph).
struct PlainRow<Trailing: View>: View {
    var systemImage: String
    var title: String
    var subtitle: String?
    var divider = true
    var fill: Color = Nova.fill
    var ink: Color = .black
    @ViewBuilder var trailing: Trailing

    var body: some View {
        SheetRow(systemImage: systemImage, title: title, subtitle: subtitle, divider: divider,
                 minHeight: subtitle == nil ? 52 : 60, tileFill: fill, tileInk: ink) { trailing }
    }
}

extension PlainRow where Trailing == Chevron {
    init(systemImage: String, title: String, subtitle: String? = nil, divider: Bool = true,
         fill: Color = Nova.fill, ink: Color = .black) {
        self.init(systemImage: systemImage, title: title, subtitle: subtitle, divider: divider, fill: fill, ink: ink) { Chevron() }
    }
}

/// Grey pill button inside a row ("Change", "Add", "Edit").
struct RowPill: View {
    var title: String
    var height: CGFloat = 30
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).nova(14, .medium).foregroundStyle(.black)
                .padding(.horizontal, 12).frame(height: height)
                .background(Capsule().fill(Nova.fill))
        }
        .buttonStyle(.plain)
    }
}

/// Card brand chip, 44×30 (canvas: Wallet).
struct BrandChip: View {
    var brand: String?
    var body: some View {
        let b = (brand ?? "").lowercased()
        Group {
            switch b {
            case "visa":
                Text("VISA").font(.system(size: 11, weight: .heavy).italic()).foregroundStyle(.white)
                    .frame(width: 44, height: 30).background(RoundedRectangle(cornerRadius: 6).fill(Color(hex: 0x1A1F71)))
            case "mastercard":
                ZStack {
                    RoundedRectangle(cornerRadius: 6).fill(.black)
                    HStack(spacing: -6) {
                        Circle().fill(Color(hex: 0xEB001B)).frame(width: 14, height: 14)
                        Circle().fill(Color(hex: 0xF79E1B)).frame(width: 14, height: 14).opacity(0.9)
                    }
                }
                .frame(width: 44, height: 30)
            case "amex", "american_express":
                Text("AMEX").font(.system(size: 10, weight: .heavy)).foregroundStyle(.white)
                    .frame(width: 44, height: 30).background(RoundedRectangle(cornerRadius: 6).fill(Color(hex: 0x2E77BC)))
            default:
                Image(systemName: "creditcard").font(.system(size: 15, weight: .semibold)).foregroundStyle(.black)
                    .frame(width: 44, height: 30).background(RoundedRectangle(cornerRadius: 6).fill(Nova.fill))
            }
        }
        .accessibilityHidden(true)
    }
}

/// Apple Pay mark, 44×30 black.
struct ApplePayChip: View {
    var body: some View {
        HStack(spacing: 1) {
            Image(systemName: "apple.logo").font(.system(size: 11, weight: .semibold))
            Text("Pay").font(.system(size: 12, weight: .semibold))
        }
        .foregroundStyle(.white)
        .frame(width: 44, height: 30)
        .background(RoundedRectangle(cornerRadius: 6).fill(.black))
        .accessibilityHidden(true)
    }
}

extension SavedCard {
    /// "Visa ···· 4242"
    var title: String { "\((brand ?? "Card").replacingOccurrences(of: "_", with: " ").capitalized) ···· \(last4 ?? "")" }
    /// "Expires 08/28"
    var expiry: String? {
        guard let m = expMonth, let y = expYear else { return nil }
        return String(format: "Expires %02d/%02d", m, y % 100)
    }
}

extension String {
    /// "+64215550142" → "+64 21 555 0142" (NZ mobiles); other numbers stay as they are.
    var phoneDisplay: String {
        guard hasPrefix("+64"), count >= 11 else { return self }
        let d = Array(dropFirst(3))
        let a = String(d.prefix(2)), b = String(d.dropFirst(2).prefix(3)), c = String(d.dropFirst(5))
        return "+64 \(a) \(b) \(c)"
    }
}

/// Things Nova still has to supply for the account screens. Hidden while nil.
extension NovaCompany {
    static let businessOffer: String? = nil
    static let referralOffer: String? = nil
    static let creditNote: String? = nil
    static let dataRetention: String? = nil
    static let supportReplyMinutes: Int? = nil
    /// Days trips and receipts are kept after an account is deleted.
    static let receiptRetentionDays: Int? = nil
    /// Link shared by "Invite friends".
    static let inviteLink = "https://novataxis.co.nz"
}
