import SwiftUI

/// Minimal SVG path-data parser so canvas illustrations can be drawn exactly.
/// Supports M L H V C S Q T Z (absolute and relative). Arcs are approximated by a line.
struct SVGPath: Shape {
    var data: String
    var viewBox: CGSize? = nil   // when set, the path is scaled to fit the rect

    init(_ data: String, viewBox: CGSize? = nil) {
        self.data = data
        self.viewBox = viewBox
    }

    func path(in rect: CGRect) -> Path {
        var p = SVGPath.parse(data)
        if let viewBox, viewBox.width > 0, viewBox.height > 0 {
            p = p.applying(CGAffineTransform(scaleX: rect.width / viewBox.width, y: rect.height / viewBox.height))
        }
        return p.offsetBy(dx: rect.minX, dy: rect.minY)
    }

    static func parse(_ d: String) -> Path {
        var path = Path()
        var tokens = Tokenizer(d)
        var cmd: Character = "M"
        var cur = CGPoint.zero, start = CGPoint.zero
        var lastCtrl: CGPoint? = nil
        var lastQuad: CGPoint? = nil

        while let next = tokens.peek() {
            if case .command(let c) = next { cmd = c; tokens.advance() }
            let rel = cmd.isLowercase
            func pt() -> CGPoint? {
                guard let x = tokens.number(), let y = tokens.number() else { return nil }
                return rel ? CGPoint(x: cur.x + x, y: cur.y + y) : CGPoint(x: x, y: y)
            }
            switch cmd.uppercased().first! {
            case "M":
                guard let p = pt() else { return path }
                path.move(to: p); cur = p; start = p
                cmd = rel ? "l" : "L"; lastCtrl = nil; lastQuad = nil
            case "L":
                guard let p = pt() else { return path }
                path.addLine(to: p); cur = p; lastCtrl = nil; lastQuad = nil
            case "H":
                guard let x = tokens.number() else { return path }
                cur = CGPoint(x: rel ? cur.x + x : x, y: cur.y); path.addLine(to: cur); lastCtrl = nil; lastQuad = nil
            case "V":
                guard let y = tokens.number() else { return path }
                cur = CGPoint(x: cur.x, y: rel ? cur.y + y : y); path.addLine(to: cur); lastCtrl = nil; lastQuad = nil
            case "C":
                guard let c1 = pt(), let c2 = pt(), let p = pt() else { return path }
                path.addCurve(to: p, control1: c1, control2: c2); cur = p; lastCtrl = c2; lastQuad = nil
            case "S":
                let c1 = lastCtrl.map { CGPoint(x: 2 * cur.x - $0.x, y: 2 * cur.y - $0.y) } ?? cur
                guard let c2 = pt(), let p = pt() else { return path }
                path.addCurve(to: p, control1: c1, control2: c2); cur = p; lastCtrl = c2; lastQuad = nil
            case "Q":
                guard let c = pt(), let p = pt() else { return path }
                path.addQuadCurve(to: p, control: c); cur = p; lastQuad = c; lastCtrl = nil
            case "T":
                let c = lastQuad.map { CGPoint(x: 2 * cur.x - $0.x, y: 2 * cur.y - $0.y) } ?? cur
                guard let p = pt() else { return path }
                path.addQuadCurve(to: p, control: c); cur = p; lastQuad = c; lastCtrl = nil
            case "A":
                guard tokens.number() != nil, tokens.number() != nil, tokens.number() != nil,
                      tokens.number() != nil, tokens.number() != nil, let p = pt() else { return path }
                path.addLine(to: p); cur = p; lastCtrl = nil; lastQuad = nil
            case "Z":
                path.closeSubpath(); cur = start; lastCtrl = nil; lastQuad = nil
                if case .number = tokens.peek() { cmd = "L" }
                if tokens.peek() == nil { return path }
            default:
                tokens.advance()
            }
        }
        return path
    }

    private enum Token: Equatable { case command(Character), number(CGFloat) }

    private struct Tokenizer {
        private let chars: [Character]
        private var i = 0
        private var buffered: Token?

        init(_ s: String) { chars = Array(s) }

        mutating func peek() -> Token? {
            if buffered == nil { buffered = read() }
            return buffered
        }
        mutating func advance() { buffered = nil }
        mutating func number() -> CGFloat? {
            if case .number(let n) = peek() { advance(); return n }
            return nil
        }

        private mutating func read() -> Token? {
            while i < chars.count, chars[i] == " " || chars[i] == "," || chars[i] == "\n" || chars[i] == "\t" { i += 1 }
            guard i < chars.count else { return nil }
            let c = chars[i]
            if c.isLetter && c != "e" && c != "E" { i += 1; return .command(c) }
            var s = ""
            var seenDot = false, seenExp = false
            if c == "-" || c == "+" { s.append(c); i += 1 }
            while i < chars.count {
                let d = chars[i]
                if d.isNumber { s.append(d); i += 1 }
                else if d == "." && !seenDot && !seenExp { seenDot = true; s.append(d); i += 1 }
                else if (d == "e" || d == "E") && !seenExp {
                    seenExp = true; s.append(d); i += 1
                    if i < chars.count, chars[i] == "-" || chars[i] == "+" { s.append(chars[i]); i += 1 }
                } else { break }
            }
            return .number(CGFloat(Double(s) ?? 0))
        }
    }
}
