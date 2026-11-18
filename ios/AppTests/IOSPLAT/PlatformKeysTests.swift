import Security
import XCTest
@testable import App

/// Pure parts of the signer, the key store and the trust check (IOSPLAT; written, unrun: O2).
final class PlatformKeysTests: XCTestCase {
    // MARK: KeyFormats

    func testUncompressedPoint() {
        var point = Data([0x04]) + Data(repeating: 1, count: 64)
        XCTAssertTrue(KeyFormats.isUncompressedP256Point(point))
        point[0] = 0x02
        XCTAssertFalse(KeyFormats.isUncompressedP256Point(point))
        XCTAssertFalse(KeyFormats.isUncompressedP256Point(Data([0x04]) + Data(repeating: 1, count: 32)))
    }

    /// A DER ECDSA-Sig-Value with r and s of the given encodings.
    private func der(_ r: [UInt8], _ s: [UInt8]) -> Data {
        let body = [0x02, UInt8(r.count)] + r + [0x02, UInt8(s.count)] + s
        return Data([0x30, UInt8(body.count)] + body)
    }

    func testDERSignatureAccepted() {
        XCTAssertTrue(KeyFormats.isDERECDSASignature(der([UInt8](repeating: 0x11, count: 32), [UInt8](repeating: 0x22, count: 32))))
        // High bit set: a leading zero makes it 33 bytes.
        XCTAssertTrue(KeyFormats.isDERECDSASignature(der([0x00] + [UInt8](repeating: 0x81, count: 32), [0x01])))
    }

    func testDERSignatureRefused() {
        let r = [UInt8](repeating: 0x11, count: 32)
        XCTAssertFalse(KeyFormats.isDERECDSASignature(Data(r + r)), "raw r||s is not DER")
        XCTAssertFalse(KeyFormats.isDERECDSASignature(der([0x80] + r.dropFirst(), r)), "negative r")
        XCTAssertFalse(KeyFormats.isDERECDSASignature(der([0x00, 0x01], r)), "non-minimal r")
        XCTAssertFalse(KeyFormats.isDERECDSASignature(der([0x01] + r, r)), "r over 256 bits")
        XCTAssertFalse(KeyFormats.isDERECDSASignature(der(r, r) + Data([0x00])), "trailing byte")
        var wrongLength = der(r, r)
        wrongLength[1] &+= 1
        XCTAssertFalse(KeyFormats.isDERECDSASignature(wrongLength))
        XCTAssertFalse(KeyFormats.isDERECDSASignature(Data()))
    }

    // MARK: Access group

    func testTeamPrefix() {
        XCTAssertEqual(KeychainAccessGroup.teamPrefix(ofAccessGroup: "ABCDE12345.some.group"), "ABCDE12345")
        XCTAssertNil(KeychainAccessGroup.teamPrefix(ofAccessGroup: "nodot"))
        XCTAssertNil(KeychainAccessGroup.teamPrefix(ofAccessGroup: ".group"))
        XCTAssertNil(KeychainAccessGroup.teamPrefix(ofAccessGroup: "AB-C.group"))
        XCTAssertNil(KeychainAccessGroup.teamPrefix(ofAccessGroup: "ABC."))
    }

    func testInfoValueMustBeExpanded() {
        XCTAssertNil(KeychainAccessGroup.expandedInfoValue("$(AppIdentifierPrefix)x.y"))
        XCTAssertNil(KeychainAccessGroup.expandedInfoValue(""))
        XCTAssertNil(KeychainAccessGroup.expandedInfoValue(42))
        XCTAssertEqual(KeychainAccessGroup.expandedInfoValue(" T1.x.y\n"), "T1.x.y")
    }

    func testResolveOrder() {
        var probed = false
        let fromInfo = KeychainAccessGroup.resolve(infoValue: "TEAM1.a.b", probe: { probed = true; return "TEAM2.c" })
        XCTAssertEqual(fromInfo, "TEAM1.a.b")
        XCTAssertFalse(probed, "the probe runs only without a usable Info.plist value")
        let fromProbe = KeychainAccessGroup.resolve(infoValue: "$(AppIdentifierPrefix)a", probe: { "TEAM2.other" })
        XCTAssertEqual(fromProbe, "TEAM2." + Brand.appID)
        XCTAssertNil(KeychainAccessGroup.resolve(infoValue: nil, probe: { nil }))
    }

    // MARK: Keychain items

    func testItemQueries() {
        let items = KeychainItems(accessGroup: "T.group")
        let one = items.query(service: "svc", name: "n")
        XCTAssertEqual(one[kSecAttrService as String] as? String, "svc")
        XCTAssertEqual(one[kSecAttrAccount as String] as? String, "n")
        XCTAssertEqual(one[kSecAttrAccessGroup as String] as? String, "T.group")
        XCTAssertEqual(one[kSecClass as String] as? String, kSecClassGenericPassword as String)

        let all = items.query(service: "svc", name: nil)
        XCTAssertNil(all[kSecAttrAccount as String], "purge matches every name of the service")

        let item = items.newItem(service: "svc", name: "n", value: Data("v".utf8))
        XCTAssertEqual(item[kSecAttrAccessible as String] as? String,
                       kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly as String)
        XCTAssertEqual(item[kSecValueData as String] as? Data, Data("v".utf8))

        let noGroup = KeychainItems(accessGroup: nil).query(service: "svc", name: "n")
        XCTAssertNil(noGroup[kSecAttrAccessGroup as String])
    }

    // MARK: Signer helpers

    func testSignerTagAndQuery() {
        XCTAssertNotEqual(DeviceKeySigner.tag("a"), DeviceKeySigner.tag("b"))
        let query = DeviceKeySigner.keyQuery(tag: DeviceKeySigner.tag("device-identity"), accessGroup: "T.g")
        XCTAssertEqual(query[kSecAttrKeyClass as String] as? String, kSecAttrKeyClassPrivate as String)
        XCTAssertEqual(query[kSecAttrKeyType as String] as? String, kSecAttrKeyTypeECSECPrimeRandom as String)
        XCTAssertEqual(query[kSecAttrAccessGroup as String] as? String, "T.g")
    }

    func testCreationAttributes() throws {
        var error: Unmanaged<CFError>?
        let access = try XCTUnwrap(SecAccessControlCreateWithFlags(
            nil, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly, [], &error))
        let tag = DeviceKeySigner.tag("device-identity")
        let enclave = DeviceKeySigner.creationAttributes(tag: tag, label: "device-identity",
                                                         accessGroup: "T.g", access: access, enclave: true)
        XCTAssertEqual(enclave[kSecAttrTokenID as String] as? String, kSecAttrTokenIDSecureEnclave as String)
        XCTAssertEqual(enclave[kSecAttrKeySizeInBits as String] as? Int, 256)
        XCTAssertEqual(enclave[kSecAttrAccessGroup as String] as? String, "T.g")
        let priv = try XCTUnwrap(enclave[kSecPrivateKeyAttrs as String] as? [String: Any])
        XCTAssertEqual(priv[kSecAttrIsPermanent as String] as? Bool, true)
        XCTAssertEqual(priv[kSecAttrApplicationTag as String] as? Data, tag)

        let software = DeviceKeySigner.creationAttributes(tag: tag, label: "device-identity",
                                                          accessGroup: nil, access: access, enclave: false)
        XCTAssertNil(software[kSecAttrTokenID as String])
        XCTAssertNil(software[kSecAttrAccessGroup as String])
    }

    func testHardwareLevelFromToken() {
        XCTAssertEqual(DeviceKeySigner.level(tokenID: kSecAttrTokenIDSecureEnclave as String), .secureEnclave)
        XCTAssertEqual(DeviceKeySigner.level(tokenID: nil), .software)
    }

    // MARK: Errors

    func testStatusMapping() {
        XCTAssertEqual(PlatformErrors.from(errSecUserCanceled, operation: "x"), .Cancelled)
        if case .Unavailable = PlatformErrors.from(errSecInteractionNotAllowed, operation: "x") {} else {
            XCTFail("a locked keychain is unavailable, not a failure")
        }
        if case .Unavailable = PlatformErrors.from(PlatformErrors.missingEntitlement, operation: "x") {} else {
            XCTFail("a missing entitlement is unavailable")
        }
        if case .Denied = PlatformErrors.from(errSecAuthFailed, operation: "x") {} else { XCTFail() }
        if case .Failed(let message) = PlatformErrors.from(errSecParam, operation: "keychain read") {
            XCTAssertTrue(message.hasPrefix("keychain read"))
        } else { XCTFail() }
    }

    // MARK: Trust host

    func testTrustHost() {
        XCTAssertEqual(TrustHost.normalized(" Relay.Example.COM. "), "relay.example.com")
        XCTAssertEqual(TrustHost.normalized("[2001:db8::1]"), "2001:db8::1")
        XCTAssertEqual(TrustHost.normalized("10.0.0.1"), "10.0.0.1")
        XCTAssertNil(TrustHost.normalized(""))
        XCTAssertNil(TrustHost.normalized("host:443"), "a port is not a host")
        XCTAssertNil(TrustHost.normalized("a b"))
        XCTAssertNil(TrustHost.normalized("a/b"))
    }

    func testTrustRefusesEmptyAndGarbage() {
        let verifier = SecTrustVerifier()
        XCTAssertThrowsError(try verifier.verifyChain(host: "example.com", chain: []))
        XCTAssertThrowsError(try verifier.verifyChain(host: "example.com", chain: [Data([1, 2, 3])]))
        XCTAssertThrowsError(try verifier.verifyChain(host: "", chain: [Data([1])]))
    }
}
