import CoreLocation
import Foundation
import MapKit
import Security
import BlindAssistShared

/// Scheme A Walking Navigation Adapter for iPadOS.
/// Supports:
/// 1. AMap (Gaode) Web Service POI Search + Walking Route (`v3/direction/walking`) with WGS-84 -> GCJ-02 GPS alignment;
/// 2. Automatic zero-key fallback to native Apple `MapKit` (`MKDirections` `.walking`, preserving native coordinates);
/// 3. One-tap indoor simulated AMap walking route replay for indoor testing;
/// 4. Generation-guarded async cancellations and strict CoreLocation accuracy & authorization validation.
final class IOSNavigationAdapter: NSObject, CLLocationManagerDelegate {

    var onTelemetry: ((NavigationTelemetry) -> Void)?

    private let locationManager = CLLocationManager()
    private var simTimer: Timer?
    private var activeSteps: [StepItem] = []
    private var stepIndex: Int = 0
    private var currentDestination: String = "中关村地铁站A口"
    private var activeProviderState: NavigationConnectionState = .disconnected
    private var routeUsesGcj02: Bool = false
    private var sessionGeneration: Int = 0
    private var isPlanningRoute: Bool = false
    private var activeUrlTask: URLSessionDataTask?
    private var activeLocalSearch: MKLocalSearch?
    private var activeDirections: MKDirections?

    private struct StepItem {
        let road: String
        let maneuver: ManeuverType
        let distanceM: Int
        let instruction: String
        let endLat: Double
        let endLon: Double
    }

    private static let keychainService = "com.blindassist.pad.amap"
    private static let keychainAccount = "amap_web_api_key"

    override init() {
        super.init()
        locationManager.delegate = self
        locationManager.desiredAccuracy = kCLLocationAccuracyBestForNavigation
    }

    func loadAmapKey() -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.keychainService,
            kSecAttrAccount as String: Self.keychainAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data else { return "" }
        return String(data: data, encoding: .utf8) ?? ""
    }

    func saveAmapKey(_ key: String) {
        let base: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: Self.keychainService,
            kSecAttrAccount as String: Self.keychainAccount
        ]
        SecItemDelete(base as CFDictionary)
        let trimmed = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let data = trimmed.data(using: .utf8) else { return }
        var add = base
        add[kSecValueData as String] = data
        add[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
    }

    func startSimulatedWalkingReplay(destination: String = "中关村地铁站A口") {
        stop()
        sessionGeneration += 1
        let gen = sessionGeneration
        currentDestination = destination
        let steps: [(String, ManeuverType, Int, (Int) -> String)] = [
            ("学院路辅路", .turnRight, 34, { rem in "\(rem)米后路口右转进入中关村南大街" }),
            ("中关村南大街", .crosswalk, 24, { rem in "\(rem)米后通过斑马线人行横道" }),
            ("地铁无障碍通道", .straight, 14, { rem in "沿盲道直行\(rem)米到达\(destination)" })
        ]
        var idx = 0
        var rem = steps[0].2

        let emitStep = { [weak self] in
            guard let self, self.sessionGeneration == gen else { return }
            let cur = steps[idx]
            let future = steps.dropFirst(idx + 1).reduce(0) { $0 + $1.2 }
            let arrived = (idx == steps.count - 1 && rem <= 2)
            let telemetry = NavigationTelemetry(
                state: .simulatedRouting,
                destinationName: destination,
                roadName: cur.0,
                maneuver: arrived ? .arrived : cur.1,
                distanceToManeuverM: Int32(arrived ? 0 : rem),
                remainingTotalM: Int32((arrived ? 0 : rem) + future),
                gpsAccuracyM: KotlinFloat(value: Float(5.0)),
                companionUrl: "iPad 本机直航 / 模拟高德回放",
                instructionText: arrived ? "已到达终点\(destination)" : cur.3(rem)
            )
            self.onTelemetry?(telemetry)
            if arrived {
                self.simTimer?.invalidate()
                self.simTimer = nil
                return
            }
            rem -= 6
            if rem <= 2 && idx < steps.count - 1 {
                idx += 1
                rem = steps[idx].2
            }
        }
        emitStep()
        simTimer = Timer.scheduledTimer(withTimeInterval: 1.1, repeats: true) { _ in emitStep() }
    }

    func startLiveWalkingNavigation(destinationQuery: String) {
        stop()
        sessionGeneration += 1
        let gen = sessionGeneration
        currentDestination = destinationQuery.isEmpty ? "中关村地铁站A口" : destinationQuery

        let authStatus = locationManager.authorizationStatus
        if authStatus == .denied || authStatus == .restricted {
            emitPermissionOrSignalPaused(message: "定位权限未开启，请在系统设置开启定位或使用室内模拟回放")
            return
        }

        activeProviderState = .amapRouting
        locationManager.requestWhenInUseAuthorization()
        locationManager.startUpdatingLocation()

        if let loc = locationManager.location, loc.horizontalAccuracy >= 0 {
            planLiveRoute(from: loc, query: currentDestination, generation: gen)
        }
    }

    func stop() {
        sessionGeneration += 1
        isPlanningRoute = false
        simTimer?.invalidate()
        simTimer = nil
        activeUrlTask?.cancel()
        activeUrlTask = nil
        activeLocalSearch?.cancel()
        activeLocalSearch = nil
        activeDirections?.cancel()
        activeDirections = nil
        locationManager.stopUpdatingLocation()
        activeSteps = []
        stepIndex = 0
        routeUsesGcj02 = false
        activeProviderState = .disconnected
        onTelemetry?(
            NavigationTelemetry(
                state: .disconnected,
                destinationName: nil,
                roadName: nil,
                maneuver: .straight,
                distanceToManeuverM: 0,
                remainingTotalM: 0,
                gpsAccuracyM: nil,
                companionUrl: nil,
                instructionText: nil
            )
        )
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard activeProviderState != .disconnected else { return }
        let status = manager.authorizationStatus
        if status == .denied || status == .restricted {
            locationManager.stopUpdatingLocation()
            emitPermissionOrSignalPaused(message: "定位权限已拒绝，已挂起实景路线引导")
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let loc = locations.last,
              activeProviderState != .disconnected,
              loc.horizontalAccuracy >= 0 else { return }

        if activeSteps.isEmpty {
            if !isPlanningRoute {
                planLiveRoute(from: loc, query: currentDestination, generation: sessionGeneration)
            }
            return
        }

        let acc = Float(loc.horizontalAccuracy)
        if acc > 22.0 {
            onTelemetry?(
                NavigationTelemetry(
                    state: .gpsWeakPaused,
                    destinationName: currentDestination,
                    roadName: nil,
                    maneuver: .straight,
                    distanceToManeuverM: 0,
                    remainingTotalM: 0,
                    gpsAccuracyM: KotlinFloat(value: acc),
                    companionUrl: "iPad CoreLocation",
                    instructionText: "卫星信号弱，暂停路线引导"
                )
            )
            return
        }

        let curLoc: CLLocation
        if routeUsesGcj02 {
            let (gcjLat, gcjLon) = Self.wgs84ToGcj02(lat: loc.coordinate.latitude, lon: loc.coordinate.longitude)
            curLoc = CLLocation(latitude: gcjLat, longitude: gcjLon)
        } else {
            curLoc = loc
        }

        let cur = activeSteps[stepIndex]
        var dist = Int(curLoc.distance(from: CLLocation(latitude: cur.endLat, longitude: cur.endLon)))
        if dist <= 9 && stepIndex < activeSteps.count - 1 {
            stepIndex += 1
        }
        let updated = activeSteps[stepIndex]
        dist = Int(curLoc.distance(from: CLLocation(latitude: updated.endLat, longitude: updated.endLon)))
        let remTotal = dist + activeSteps.dropFirst(stepIndex + 1).reduce(0) { $0 + $1.distanceM }
        let isArrived = (stepIndex == activeSteps.count - 1 && dist <= 4)

        onTelemetry?(
            NavigationTelemetry(
                state: .amapRouting,
                destinationName: currentDestination,
                roadName: updated.road,
                maneuver: isArrived ? .arrived : (updated.maneuver == .arrived ? .straight : updated.maneuver),
                distanceToManeuverM: Int32(isArrived ? 0 : dist),
                remainingTotalM: Int32(isArrived ? 0 : remTotal),
                gpsAccuracyM: KotlinFloat(value: acc),
                companionUrl: routeUsesGcj02 ? "iPad 高德 Web 直航" : "iPad Apple MapKit 直航",
                instructionText: isArrived ? "已到达终点\(currentDestination)" : "\(dist)米后，\(updated.instruction)"
            )
        )
    }

    private func emitPermissionOrSignalPaused(message: String) {
        onTelemetry?(
            NavigationTelemetry(
                state: .gpsWeakPaused,
                destinationName: currentDestination,
                roadName: nil,
                maneuver: .straight,
                distanceToManeuverM: 0,
                remainingTotalM: 0,
                gpsAccuracyM: nil,
                companionUrl: "iPad CoreLocation",
                instructionText: message
            )
        )
    }

    private func planLiveRoute(from origin: CLLocation, query: String, generation: Int) {
        isPlanningRoute = true
        let amapKey = loadAmapKey()
        if !amapKey.isEmpty {
            planViaAmapWeb(origin: origin, query: query, key: amapKey, generation: generation)
        } else {
            planViaAppleMapKit(origin: origin, query: query, generation: generation)
        }
    }

    private func planViaAmapWeb(origin: CLLocation, query: String, key: String, generation: Int) {
        let (oLat, oLon) = Self.wgs84ToGcj02(lat: origin.coordinate.latitude, lon: origin.coordinate.longitude)
        guard let kw = query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let poiURL = URL(string: "https://restapi.amap.com/v3/place/text?keywords=\(kw)&offset=1&page=1&key=\(key)") else {
            planViaAppleMapKit(origin: origin, query: query, generation: generation)
            return
        }

        let poiTask = URLSession.shared.dataTask(with: poiURL) { [weak self] data, _, _ in
            guard let self else { return }
            guard let data,
                  let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let pois = root["pois"] as? [[String: Any]],
                  let locStr = pois.first?["location"] as? String else {
                DispatchQueue.main.async {
                    guard self.sessionGeneration == generation else { return }
                    self.planViaAppleMapKit(origin: origin, query: query, generation: generation)
                }
                return
            }
            let parts = locStr.split(separator: ",")
            guard parts.count == 2,
                  let dLon = Double(parts[0]),
                  let dLat = Double(parts[1]),
                  let walkURL = URL(string: "https://restapi.amap.com/v3/direction/walking?origin=\(oLon),\(oLat)&destination=\(dLon),\(dLat)&key=\(key)") else {
                DispatchQueue.main.async {
                    if self.sessionGeneration == generation { self.isPlanningRoute = false }
                }
                return
            }

            let walkTask = URLSession.shared.dataTask(with: walkURL) { [weak self] wData, _, _ in
                guard let self else { return }
                guard let wData,
                      let wRoot = try? JSONSerialization.jsonObject(with: wData) as? [String: Any],
                      let route = wRoot["route"] as? [String: Any],
                      let paths = route["paths"] as? [[String: Any]],
                      let steps = paths.first?["steps"] as? [[String: Any]] else {
                    DispatchQueue.main.async {
                        if self.sessionGeneration == generation { self.isPlanningRoute = false }
                    }
                    return
                }

                var parsed: [StepItem] = []
                for s in steps {
                    let inst = (s["instruction"] as? String) ?? "直行"
                    let road = (s["road"] as? String) ?? "当前道路"
                    let dist = Int((s["distance"] as? String) ?? "20") ?? 20
                    let poly = ((s["polyline"] as? String) ?? "\(dLon),\(dLat)").split(separator: ";").last ?? ""
                    let ep = poly.split(separator: ",")
                    let eLon = ep.first.flatMap { Double($0) } ?? dLon
                    let eLat = ep.dropFirst().first.flatMap { Double($0) } ?? dLat
                    parsed.append(StepItem(
                        road: road,
                        maneuver: Self.parseManeuver(inst),
                        distanceM: dist,
                        instruction: inst,
                        endLat: eLat,
                        endLon: eLon
                    ))
                }
                DispatchQueue.main.async {
                    guard self.sessionGeneration == generation else { return }
                    self.isPlanningRoute = false
                    self.routeUsesGcj02 = true
                    self.activeSteps = parsed
                    self.stepIndex = 0
                    self.activeProviderState = .amapRouting
                }
            }
            DispatchQueue.main.async {
                guard self.sessionGeneration == generation else {
                    walkTask.cancel()
                    return
                }
                self.activeUrlTask = walkTask
                walkTask.resume()
            }
        }
        activeUrlTask = poiTask
        poiTask.resume()
    }

    private func planViaAppleMapKit(origin: CLLocation, query: String, generation: Int) {
        let searchReq = MKLocalSearch.Request()
        searchReq.naturalLanguageQuery = query
        searchReq.region = MKCoordinateRegion(center: origin.coordinate, latitudinalMeters: 8000, longitudinalMeters: 8000)
        let search = MKLocalSearch(request: searchReq)
        activeLocalSearch = search
        search.start { [weak self] response, _ in
            guard let self, self.sessionGeneration == generation else { return }
            guard let destItem = response?.mapItems.first else {
                self.isPlanningRoute = false
                return
            }
            let dirReq = MKDirections.Request()
            dirReq.source = MKMapItem(placemark: MKPlacemark(coordinate: origin.coordinate))
            dirReq.destination = destItem
            dirReq.transportType = .walking
            let directions = MKDirections(request: dirReq)
            self.activeDirections = directions
            directions.calculate { [weak self] dirRes, _ in
                guard let self, self.sessionGeneration == generation else { return }
                self.isPlanningRoute = false
                guard let route = dirRes?.routes.first else { return }
                let parsed: [StepItem] = route.steps.filter { !$0.instructions.isEmpty }.map { s in
                    let endCoord: CLLocationCoordinate2D
                    if s.polyline.pointCount > 0 {
                        endCoord = s.polyline.points()[s.polyline.pointCount - 1].coordinate
                    } else {
                        endCoord = destItem.placemark.coordinate
                    }
                    return StepItem(
                        road: s.instructions,
                        maneuver: Self.parseManeuver(s.instructions),
                        distanceM: max(8, Int(s.distance)),
                        instruction: s.instructions,
                        endLat: endCoord.latitude,
                        endLon: endCoord.longitude
                    )
                }
                self.routeUsesGcj02 = false
                self.activeSteps = parsed
                self.stepIndex = 0
                self.activeProviderState = .amapRouting
            }
        }
    }

    private static func parseManeuver(_ text: String) -> ManeuverType {
        if text.contains("到达") { return .arrived }
        if text.contains("人行横道") || text.contains("过街") { return .crosswalk }
        if text.contains("左转") || text.contains("left") { return .turnLeft }
        if text.contains("右转") || text.contains("right") { return .turnRight }
        return .straight
    }

    private static func wgs84ToGcj02(lat: Double, lon: Double) -> (Double, Double) {
        if lon < 72.004 || lon > 137.8347 || lat < 0.8293 || lat > 55.8271 { return (lat, lon) }
        let a = 6378245.0, ee = 0.00669342162296594323
        let x = lon - 105.0, y = lat - 35.0
        var dLat = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        dLat += (20.0 * sin(6.0 * x * .pi) + 20.0 * sin(2.0 * x * .pi)) * 2.0 / 3.0
        dLat += (20.0 * sin(y * .pi) + 40.0 * sin(y / 3.0 * .pi)) * 2.0 / 3.0
        dLat += (160.0 * sin(y / 12.0 * .pi) + 320.0 * sin(y * .pi / 30.0)) * 2.0 / 3.0

        var dLon = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        dLon += (20.0 * sin(6.0 * x * .pi) + 20.0 * sin(2.0 * x * .pi)) * 2.0 / 3.0
        dLon += (20.0 * sin(x * .pi) + 40.0 * sin(x / 3.0 * .pi)) * 2.0 / 3.0
        dLon += (150.0 * sin(x / 12.0 * .pi) + 300.0 * sin(x / 30.0 * .pi)) * 2.0 / 3.0

        let radLat = lat / 180.0 * .pi
        var magic = sin(radLat)
        magic = 1 - ee * magic * magic
        let sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * .pi)
        dLon = (dLon * 180.0) / (a / sqrtMagic * cos(radLat) * .pi)
        return (lat + dLat, lon + dLon)
    }
}
