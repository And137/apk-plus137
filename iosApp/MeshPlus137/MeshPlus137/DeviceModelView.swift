/*
 * Copyright (c) 2026 Meshtastic LLC
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

import Combine
import ImageIO
import MeshPlus
import RealityKit
import SwiftUI
import UIKit

/// The 3D device model on RealityKit, for the shared code's `DeviceModelRenderer`. RealityKit reads no glTF, so
/// `GlbModel` parses the GLB the flasher serves (meshes, node transforms, PBR factors, embedded images) itself.
@available(iOS 18.0, *)
nonisolated final class DeviceModelService: NSObject, DeviceModelRenderer {
    static let shared = DeviceModelService()

    func createView(scene: DeviceModelScene, events: DeviceModelEvents) -> UIView {
        MainActor.assumeIsolated {
            let host = DeviceModelHostView(events: events)
            host.apply(scene)
            return host
        }
    }

    func updateView(view: UIView, scene: DeviceModelScene) {
        MainActor.assumeIsolated {
            (view as? DeviceModelHostView)?.apply(scene)
        }
    }
}

/// Keeps the SwiftUI controller alive for as long as Compose shows its view.
@available(iOS 18.0, *)
final class DeviceModelHostView: UIView {
    let state: DeviceModelState
    private let controller: UIHostingController<DeviceModelContent>

    init(events: DeviceModelEvents) {
        state = DeviceModelState(events: events)
        controller = UIHostingController(rootView: DeviceModelContent(state: state))
        super.init(frame: .zero)
        backgroundColor = .clear
        controller.view.backgroundColor = .clear
        controller.view.frame = bounds
        controller.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        addSubview(controller.view)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    func apply(_ scene: DeviceModelScene) {
        // Opaque when the shared code names a backdrop: inside a Compose dialog a clear pixel shows the screen below.
        let color = scene.background.map { argb -> UIColor in
            let value = argb.int64Value
            func channel(_ shift: Int64) -> CGFloat { CGFloat((value >> shift) & 0xFF) / 255 }
            return UIColor(red: channel(16), green: channel(8), blue: channel(0), alpha: channel(24))
        } ?? .clear
        backgroundColor = color
        controller.view.backgroundColor = color
        state.apply(scene)
    }
}

/// The orbit camera and the loaded model, shared by the SwiftUI view and the Kotlin updates.
@available(iOS 18.0, *)
final class DeviceModelState: ObservableObject {
    @Published var target: SIMD3<Float> = .zero
    @Published var distance: Float = 1
    @Published var azimuth: Float = 30
    @Published var elevation: Float = 20
    @Published var gesturesEnabled = true
    @Published private(set) var model: Entity?

    /// The distance the scene first asked for; zooming stays within a range around it.
    private(set) var homeDistance: Float = 1
    var gestureActive = false
    private let events: DeviceModelEvents
    private var glb: Data?
    private var hdrPath: String?
    private var loading: Task<Void, Never>?

    init(events: DeviceModelEvents) {
        self.events = events
    }

    func apply(_ scene: DeviceModelScene) {
        gesturesEnabled = scene.gesturesEnabled
        if !gestureActive {
            target = SIMD3(scene.targetX, scene.targetY, scene.targetZ)
            if model == nil { homeDistance = scene.distance }
            distance = scene.distance
            azimuth = scene.azimuthDegrees
            elevation = scene.elevationDegrees
        }
        let newGlb = scene.glb
        if newGlb != glb || scene.hdrPath != hdrPath {
            glb = newGlb
            hdrPath = scene.hdrPath
            load()
        }
    }

    func reportCamera() {
        events.cameraMoved(distance: distance, azimuthDegrees: azimuth, elevationDegrees: elevation)
    }

    private func load() {
        loading?.cancel()
        model = nil
        guard let glb else { return }
        let hdrPath = hdrPath
        loading = Task { [weak self] in
            do {
                let parsed = try await Task.detached(priority: .userInitiated) { try GlbModel(glb: glb) }.value
                let light = await Self.lightProbe(hdrPath)
                let entity = try await parsed.makeEntity(light: light)
                guard !Task.isCancelled else { return }
                self?.model = entity
            } catch {
                guard !Task.isCancelled else { return }
                self?.events.failed(message: "\(error)")
            }
        }
    }

    /// Probes already built: turning one into lighting takes seconds, and every banana toggle makes a new view.
    private static var lightProbes: [String: EnvironmentResource] = [:]

    /// The studio probe the other platforms light the model with, from the bundled compose resources.
    private static func lightProbe(_ path: String?) async -> EnvironmentResource? {
        guard let path else { return nil }
        if let cached = lightProbes[path] { return cached }
        let url = Bundle.main.bundleURL.appendingPathComponent("compose-resources").appendingPathComponent(path)
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let image = CGImageSourceCreateImageAtIndex(source, 0, nil),
              let probe = try? await EnvironmentResource(equirectangular: image)
        else { return nil }
        lightProbes[path] = probe
        return probe
    }
}

/// The scene over a transparent backdrop, orbited by drag and zoomed by pinch like on Android.
@available(iOS 18.0, *)
struct DeviceModelContent: View {
    @ObservedObject var state: DeviceModelState
    @State private var dragStart: (azimuth: Float, elevation: Float)?
    @State private var pinchStart: Float?

    private static let degreesPerPoint: Float = 0.4
    private static let maxElevation: Float = 89
    private static let zoomRange: ClosedRange<Float> = 0.3 ... 3

    var body: some View {
        RealityView { content in
            content.camera = .virtual
            let world = Entity()
            world.name = "world"
            content.add(world)
            let camera = Entity()
            camera.name = "camera"
            camera.components.set(PerspectiveCameraComponent(near: 0.001, far: 100, fieldOfViewInDegrees: 45))
            content.add(camera)
        } update: { content in
            guard let world = content.entities.first(where: { $0.name == "world" }),
                  let camera = content.entities.first(where: { $0.name == "camera" })
            else { return }
            if let model = state.model {
                if model.parent !== world {
                    world.children.removeAll()
                    world.addChild(model)
                }
            } else {
                world.children.removeAll()
            }
            camera.look(at: state.target, from: state.target + eyeOffset(), relativeTo: nil)
        }
        .background(Color.clear)
        .gesture(orbit.simultaneously(with: zoom), including: state.gesturesEnabled ? .all : .subviews)
    }

    /// The same three-quarter orbit as the shared `orbitEyeOffset`: azimuth around Y from +Z, elevation above.
    private func eyeOffset() -> SIMD3<Float> {
        let azimuth = state.azimuth * .pi / 180
        let elevation = state.elevation * .pi / 180
        let horizontal = state.distance * cos(elevation)
        return SIMD3(horizontal * sin(azimuth), state.distance * sin(elevation), horizontal * cos(azimuth))
    }

    private var orbit: some Gesture {
        DragGesture(minimumDistance: 1)
            .onChanged { value in
                let start = dragStart ?? (state.azimuth, state.elevation)
                dragStart = start
                state.gestureActive = true
                state.azimuth = start.azimuth - Float(value.translation.width) * Self.degreesPerPoint
                state.elevation = min(
                    max(start.elevation + Float(value.translation.height) * Self.degreesPerPoint, -Self.maxElevation),
                    Self.maxElevation
                )
            }
            .onEnded { _ in
                dragStart = nil
                finishGesture()
            }
    }

    private var zoom: some Gesture {
        MagnifyGesture()
            .onChanged { value in
                let start = pinchStart ?? state.distance
                pinchStart = start
                state.gestureActive = true
                let range = (state.homeDistance * Self.zoomRange.lowerBound) ... (state.homeDistance * Self.zoomRange.upperBound)
                state.distance = min(max(start / Float(value.magnification), range.lowerBound), range.upperBound)
            }
            .onEnded { _ in
                pinchStart = nil
                finishGesture()
            }
    }

    private func finishGesture() {
        guard dragStart == nil, pinchStart == nil else { return }
        state.gestureActive = false
        state.reportCamera()
    }
}

// MARK: - GLB

/// Why a model could not be read.
enum GlbError: Error {
    case notGlb
    case unsupported(String)
}

/// A binary glTF 2.0 file, parsed into plain data off the main thread. Only what device models use: triangle meshes
/// with positions, normals and UVs, node transforms, metallic-roughness factors and embedded base color images.
nonisolated struct GlbModel: Sendable {
    struct Primitive: Sendable {
        var positions: [SIMD3<Float>]
        var normals: [SIMD3<Float>]?
        var uvs: [SIMD2<Float>]?
        var indices: [UInt32]
        var material: Int?
    }

    struct Material: Sendable {
        var baseColor = SIMD4<Float>(1, 1, 1, 1)
        var baseColorImage: Int?
        var metallic: Float = 1
        var roughness: Float = 1
        var emissive = SIMD3<Float>(0, 0, 0)
        var alphaMode = "OPAQUE"
        var alphaCutoff: Float = 0.5
        var doubleSided = false
    }

    struct Node: Sendable {
        var transform: simd_float4x4
        var mesh: Int?
        var children: [Int]
    }

    var meshes: [[Primitive]] = []
    var materials: [Material] = []
    var nodes: [Node] = []
    var roots: [Int] = []
    var images: [Data] = []

    private static let magic: UInt32 = 0x4654_6C67 // "glTF"
    private static let jsonChunk: UInt32 = 0x4E4F_534A // "JSON"
    private static let binChunk: UInt32 = 0x004E_4942 // "BIN\0"

    init(glb: Data) throws {
        let bytes = [UInt8](glb)
        func u32(_ at: Int) -> UInt32 {
            UInt32(bytes[at]) | UInt32(bytes[at + 1]) << 8 | UInt32(bytes[at + 2]) << 16 | UInt32(bytes[at + 3]) << 24
        }
        guard bytes.count >= 20, u32(0) == Self.magic, u32(4) == 2 else { throw GlbError.notGlb }
        var json: [String: Any]?
        var bin: [UInt8] = []
        var offset = 12
        while offset + 8 <= bytes.count {
            let length = Int(u32(offset))
            let type = u32(offset + 4)
            let start = offset + 8
            guard start + length <= bytes.count else { throw GlbError.notGlb }
            if type == Self.jsonChunk {
                json = try JSONSerialization.jsonObject(with: Data(bytes[start ..< start + length])) as? [String: Any]
            } else if type == Self.binChunk {
                bin = Array(bytes[start ..< start + length])
            }
            offset = start + length
        }
        guard let json else { throw GlbError.notGlb }
        let reader = AccessorReader(json: json, bin: bin)

        for mesh in json.array("meshes") {
            var primitives: [Primitive] = []
            for primitive in (mesh["primitives"] as? [[String: Any]]) ?? [] {
                let mode = primitive.int("mode") ?? 4
                guard mode == 4 else { continue } // triangles only
                guard let attributes = primitive["attributes"] as? [String: Any],
                      let position = attributes.int("POSITION")
                else { continue }
                let positions = try reader.vectors3(position)
                let normals = try attributes.int("NORMAL").map { try reader.vectors3($0) }
                // glTF counts V from the top of the image, RealityKit from the bottom.
                let uvs = try attributes.int("TEXCOORD_0").map { index in
                    let flat = try reader.floats(index, components: 2)
                    return (0 ..< flat.count / 2).map { SIMD2(flat[$0 * 2], 1 - flat[$0 * 2 + 1]) }
                }
                let indices = try primitive.int("indices").map { try reader.indices($0) }
                    ?? (0 ..< UInt32(positions.count)).map { $0 }
                primitives.append(
                    Primitive(
                        positions: positions, normals: normals, uvs: uvs, indices: indices,
                        material: primitive.int("material")
                    )
                )
            }
            meshes.append(primitives)
        }

        let textures = json.array("textures")
        for item in json.array("materials") {
            var material = Material()
            let pbr = item["pbrMetallicRoughness"] as? [String: Any] ?? [:]
            if let factor = pbr["baseColorFactor"] as? [NSNumber], factor.count == 4 {
                material.baseColor = SIMD4(factor.map(\.floatValue))
            }
            if let texture = (pbr["baseColorTexture"] as? [String: Any])?.int("index"), texture < textures.count {
                material.baseColorImage = textures[texture].int("source")
            }
            material.metallic = pbr.float("metallicFactor") ?? 1
            material.roughness = pbr.float("roughnessFactor") ?? 1
            if let emissive = item["emissiveFactor"] as? [NSNumber], emissive.count == 3 {
                material.emissive = SIMD3(emissive.map(\.floatValue))
            }
            material.alphaMode = item["alphaMode"] as? String ?? "OPAQUE"
            material.alphaCutoff = item.float("alphaCutoff") ?? 0.5
            material.doubleSided = item["doubleSided"] as? Bool ?? false
            materials.append(material)
        }

        for image in json.array("images") {
            guard let view = image.int("bufferView") else {
                images.append(Data())
                continue
            }
            images.append(Data(try reader.bufferView(view)))
        }

        for node in json.array("nodes") {
            nodes.append(Node(transform: Self.transform(of: node), mesh: node.int("mesh"), children: node.ints("children")))
        }
        let scenes = json.array("scenes")
        let sceneIndex = json.int("scene") ?? 0
        if sceneIndex < scenes.count {
            roots = scenes[sceneIndex].ints("nodes")
        } else {
            // No scene: every node no other node holds is a root.
            let held = Set(nodes.flatMap(\.children))
            roots = nodes.indices.filter { !held.contains($0) }
        }
    }

    private static func transform(of node: [String: Any]) -> simd_float4x4 {
        if let matrix = node["matrix"] as? [NSNumber], matrix.count == 16 {
            let m = matrix.map(\.floatValue)
            return simd_float4x4(
                SIMD4(m[0], m[1], m[2], m[3]),
                SIMD4(m[4], m[5], m[6], m[7]),
                SIMD4(m[8], m[9], m[10], m[11]),
                SIMD4(m[12], m[13], m[14], m[15])
            )
        }
        var transform = Transform.identity
        if let t = node["translation"] as? [NSNumber], t.count == 3 {
            transform.translation = SIMD3(t.map(\.floatValue))
        }
        if let r = node["rotation"] as? [NSNumber], r.count == 4 {
            transform.rotation = simd_quatf(vector: SIMD4(r.map(\.floatValue)))
        }
        if let s = node["scale"] as? [NSNumber], s.count == 3 {
            transform.scale = SIMD3(s.map(\.floatValue))
        }
        return transform.matrix
    }
}

/// Reads glTF accessors out of the binary chunk.
nonisolated private struct AccessorReader {
    let json: [String: Any]
    let bin: [UInt8]

    private static let componentSizes = [5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4]

    func bufferView(_ index: Int) throws -> ArraySlice<UInt8> {
        let views = json.array("bufferViews")
        guard index < views.count else { throw GlbError.notGlb }
        let view = views[index]
        guard (view.int("buffer") ?? 0) == 0 else { throw GlbError.unsupported("external buffer") }
        let start = view.int("byteOffset") ?? 0
        let length = view.int("byteLength") ?? 0
        guard start >= 0, start + length <= bin.count else { throw GlbError.notGlb }
        return bin[start ..< start + length]
    }

    /// The accessor's elements, [components] floats each, one after another, whatever their component type.
    func floats(_ index: Int, components: Int) throws -> [Float] {
        let (accessor, data, stride, size) = try layout(index, components: components)
        let type = accessor.int("componentType") ?? 5126
        let normalized = accessor["normalized"] as? Bool ?? false
        let count = accessor.int("count") ?? 0
        let base = data.startIndex
        guard count == 0 || base + (count - 1) * stride + components * size <= data.endIndex else {
            throw GlbError.notGlb
        }
        var result = [Float]()
        result.reserveCapacity(count * components)
        for element in 0 ..< count {
            for component in 0 ..< components {
                result.append(Self.read(data, at: base + element * stride + component * size, type: type, normalized: normalized))
            }
        }
        return result
    }

    func vectors3(_ index: Int) throws -> [SIMD3<Float>] {
        let flat = try floats(index, components: 3)
        return (0 ..< flat.count / 3).map { SIMD3(flat[$0 * 3], flat[$0 * 3 + 1], flat[$0 * 3 + 2]) }
    }

    func indices(_ index: Int) throws -> [UInt32] {
        let (accessor, data, stride, size) = try layout(index, components: 1)
        let type = accessor.int("componentType") ?? 5125
        let count = accessor.int("count") ?? 0
        let base = data.startIndex
        return try (0 ..< count).map { element in
            let at = base + element * stride
            guard at + size <= data.endIndex else { throw GlbError.notGlb }
            switch type {
            case 5121: return UInt32(data[at])
            case 5123: return UInt32(data[at]) | UInt32(data[at + 1]) << 8
            default:
                return UInt32(data[at]) | UInt32(data[at + 1]) << 8 | UInt32(data[at + 2]) << 16
                    | UInt32(data[at + 3]) << 24
            }
        }
    }

    private func layout(_ index: Int, components: Int) throws
        -> (accessor: [String: Any], data: ArraySlice<UInt8>, stride: Int, size: Int)
    {
        let accessors = json.array("accessors")
        guard index < accessors.count else { throw GlbError.notGlb }
        let accessor = accessors[index]
        guard accessor["sparse"] == nil else { throw GlbError.unsupported("sparse accessor") }
        guard let viewIndex = accessor.int("bufferView") else { throw GlbError.unsupported("accessor without data") }
        let view = json.array("bufferViews")[viewIndex]
        let type = accessor.int("componentType") ?? 5126
        guard let size = Self.componentSizes[type] else { throw GlbError.unsupported("component type \(type)") }
        let whole = try bufferView(viewIndex)
        let offset = accessor.int("byteOffset") ?? 0
        guard offset <= whole.count else { throw GlbError.notGlb }
        let data = whole.dropFirst(offset)
        let stride = view.int("byteStride") ?? (size * components)
        return (accessor, data, stride, size)
    }

    private static func read(_ data: ArraySlice<UInt8>, at: Int, type: Int, normalized: Bool) -> Float {
        switch type {
        case 5126:
            let bits = UInt32(data[at]) | UInt32(data[at + 1]) << 8 | UInt32(data[at + 2]) << 16
                | UInt32(data[at + 3]) << 24
            return Float(bitPattern: bits)
        case 5123:
            let value = Float(UInt16(data[at]) | UInt16(data[at + 1]) << 8)
            return normalized ? value / 65535 : value
        case 5121:
            let value = Float(data[at])
            return normalized ? value / 255 : value
        case 5122:
            let value = Float(Int16(bitPattern: UInt16(data[at]) | UInt16(data[at + 1]) << 8))
            return normalized ? max(value / 32767, -1) : value
        case 5120:
            let value = Float(Int8(bitPattern: data[at]))
            return normalized ? max(value / 127, -1) : value
        default:
            let value = Float(UInt32(data[at]) | UInt32(data[at + 1]) << 8 | UInt32(data[at + 2]) << 16
                | UInt32(data[at + 3]) << 24)
            return value
        }
    }
}

@available(iOS 18.0, *)
extension GlbModel {
    /// The model as RealityKit entities, lit by [light] when there is one.
    @MainActor
    func makeEntity(light: EnvironmentResource?) async throws -> Entity {
        var textures: [Int: TextureResource] = [:]
        for (index, data) in images.enumerated() where !data.isEmpty {
            guard let source = CGImageSourceCreateWithData(data as CFData, nil),
                  let image = CGImageSourceCreateImageAtIndex(source, 0, nil)
            else { continue }
            textures[index] = try? await TextureResource(image: image, options: .init(semantic: .color))
        }
        let materials = self.materials.map { Self.realityMaterial($0, textures: textures) }
        var meshResources: [[(MeshResource, Int?)]] = []
        for primitives in meshes {
            var parts: [(MeshResource, Int?)] = []
            for primitive in primitives {
                var descriptor = MeshDescriptor()
                descriptor.positions = MeshBuffers.Positions(primitive.positions)
                if let normals = primitive.normals, normals.count == primitive.positions.count {
                    descriptor.normals = MeshBuffers.Normals(normals)
                }
                if let uvs = primitive.uvs, uvs.count == primitive.positions.count {
                    descriptor.textureCoordinates = MeshBuffers.TextureCoordinates(uvs)
                }
                descriptor.primitives = .triangles(primitive.indices)
                parts.append((try await MeshResource(from: [descriptor]), primitive.material))
            }
            meshResources.append(parts)
        }

        let root = Entity()
        if let light {
            root.components.set(ImageBasedLightComponent(source: .single(light)))
        }
        let sun = DirectionalLight()
        sun.light.intensity = light == nil ? 3000 : 1000
        sun.look(at: .zero, from: SIMD3(1, 2, 1.5), relativeTo: nil)
        root.addChild(sun)

        func build(_ index: Int, depth: Int) -> Entity? {
            // A malformed file could loop; real hierarchies are a few levels deep.
            guard index < nodes.count, depth < 64 else { return nil }
            let node = nodes[index]
            let entity = Entity()
            entity.transform = Transform(matrix: node.transform)
            if let mesh = node.mesh, mesh < meshResources.count {
                for (resource, material) in meshResources[mesh] {
                    let fallback = SimpleMaterial(color: .lightGray, isMetallic: false)
                    let realityMaterial: any RealityKit.Material =
                        material.flatMap { $0 < materials.count ? materials[$0] : nil } ?? fallback
                    let part = ModelEntity(mesh: resource, materials: [realityMaterial])
                    if light != nil {
                        part.components.set(ImageBasedLightReceiverComponent(imageBasedLight: root))
                    }
                    entity.addChild(part)
                }
            }
            for child in node.children {
                if let built = build(child, depth: depth + 1) { entity.addChild(built) }
            }
            return entity
        }
        for index in roots {
            if let built = build(index, depth: 0) { root.addChild(built) }
        }
        return root
    }

    @MainActor
    private static func realityMaterial(_ source: Material, textures: [Int: TextureResource]) -> PhysicallyBasedMaterial {
        var material = PhysicallyBasedMaterial()
        let color = source.baseColor
        let texture = source.baseColorImage.flatMap { textures[$0] }
        material.baseColor = .init(
            tint: UIColor(linear: SIMD3(color.x, color.y, color.z)),
            texture: texture.map { .init($0) }
        )
        material.metallic = .init(floatLiteral: source.metallic)
        material.roughness = .init(floatLiteral: source.roughness)
        if source.emissive != .zero {
            material.emissiveColor = .init(color: UIColor(linear: source.emissive))
            material.emissiveIntensity = 1
        }
        switch source.alphaMode {
        case "BLEND":
            material.blending = .transparent(opacity: .init(floatLiteral: color.w))
        case "MASK":
            material.opacityThreshold = source.alphaCutoff
        default:
            break
        }
        if source.doubleSided {
            material.faceCulling = .none
        }
        return material
    }
}

private extension UIColor {
    /// glTF colors are linear; UIKit's are sRGB.
    convenience init(linear: SIMD3<Float>) {
        func encode(_ value: Float) -> CGFloat {
            let clamped = min(max(value, 0), 1)
            return CGFloat(clamped <= 0.003_130_8 ? clamped * 12.92 : 1.055 * pow(clamped, 1 / 2.4) - 0.055)
        }
        self.init(red: encode(linear.x), green: encode(linear.y), blue: encode(linear.z), alpha: 1)
    }
}

nonisolated private extension Dictionary where Key == String, Value == Any {
    func int(_ key: String) -> Int? { (self[key] as? NSNumber)?.intValue }
    func float(_ key: String) -> Float? { (self[key] as? NSNumber)?.floatValue }
    func ints(_ key: String) -> [Int] { (self[key] as? [NSNumber])?.map(\.intValue) ?? [] }
    func array(_ key: String) -> [[String: Any]] { self[key] as? [[String: Any]] ?? [] }
}
