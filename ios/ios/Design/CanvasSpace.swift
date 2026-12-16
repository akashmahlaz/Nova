import SwiftUI

/// Lays content out in the canvas's own 393-pt coordinate space and scales it to the
/// available width, so illustrations keep their exact proportions on every iPhone.
struct CanvasSpace<Content: View>: View {
    var width: CGFloat = 393
    var height: CGFloat
    @ViewBuilder var content: Content

    var body: some View {
        GeometryReader { geo in
            let scale = geo.size.width / width
            content
                .frame(width: width, height: height, alignment: .topLeading)
                .scaleEffect(scale, anchor: .topLeading)
                .frame(width: geo.size.width, height: height * scale, alignment: .topLeading)
        }
        .aspectRatio(width / height, contentMode: .fit)
    }
}

extension View {
    /// Places a view with its top-left corner at canvas coordinates (x, y).
    func at(_ x: CGFloat, _ y: CGFloat) -> some View {
        self.fixedSize()
            .alignmentGuide(.leading) { _ in -x }
            .alignmentGuide(.top) { _ in -y }
    }
}

/// A ZStack whose children are placed with `.at(x, y)` in canvas coordinates.
struct Board<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        ZStack(alignment: .topLeading) { content }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}

/// Stroke helper for SVG-style lines.
extension Shape {
    func svgStroke(_ color: Color, _ width: CGFloat, dash: [CGFloat] = []) -> some View {
        self.stroke(color, style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round, dash: dash))
    }
}
