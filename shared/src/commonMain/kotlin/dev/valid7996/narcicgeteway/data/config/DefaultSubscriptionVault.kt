package dev.valid7996.narcicgeteway.data.config

/**
 * Obfuscated vault storing default subscription endpoints.
 * Keeps URLs encrypted in the source code and bytecodes to prevent
 * scraping or reuse by third parties.
 */
object DefaultSubscriptionVault {
    private val MASK: ByteArray = byteArrayOf(
        0x5E.toByte(), 0x7A.toByte(), 0x3F.toByte(), 0x91.toByte(),
        0x2B.toByte(), 0x8C.toByte(), 0x4D.toByte(), 0x1E.toByte(),
        0xF3.toByte(), 0x6A.toByte(), 0xA5.toByte(), 0x7B.toByte(),
        0x19.toByte(), 0xC4.toByte(), 0x82.toByte(), 0x5D.toByte()
    )

    private fun decode(encrypted: ByteArray): String {
        val out = ByteArray(encrypted.size)
        for (i in encrypted.indices) {
            val keyByte = MASK[i % MASK.size].toInt() xor (i * 37 and 0xFF)
            out[i] = (encrypted[i].toInt() xor keyByte).toByte()
        }
        return out.decodeToString()
    }

    private val ENC_IRANCELL = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-111).toByte(), 123.toByte(), (-55).toByte(), (-106).toByte(), (-106).toByte(), (-83).toByte(), 68.toByte(),
        (-81).toByte(), (-95).toByte(), (-122).toByte(), 11.toByte(), 99.toByte(), (-87).toByte(), 124.toByte(), (-31).toByte(),
        36.toByte(), (-44).toByte(), (-52).toByte(), 57.toByte(), 49.toByte(), (-101).toByte(), 96.toByte(), (-98).toByte(),
        (-54).toByte()
    )

    private val ENC_MCI = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-111).toByte(), 123.toByte(), (-55).toByte(), (-106).toByte(), (-106).toByte(), (-87).toByte(), 85.toByte(),
        (-89).toByte(), (-112).toByte(), (-119).toByte(), 1.toByte(), 108.toByte(), (-82).toByte(), 70.toByte(), (-23).toByte(),
        101.toByte(), (-61).toByte(), (-33).toByte(), 40.toByte()
    )

    private val ENC_WIREGUARD = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-119).toByte(), 112.toByte(), (-37).toByte(), (-116).toByte(), (-105).toByte(), (-93).toByte(), 67.toByte(),
        (-81).toByte(), (-67).toByte(), (-127).toByte(), 49.toByte(), 99.toByte(), (-86).toByte(), 64.toByte(), (-26).toByte(),
        46.toByte(), (-45).toByte(), (-119).toByte(), 40.toByte(), 45.toByte(), (-63).toByte()
    )

    private val ENC_WINDSCRIBE_WG = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-112).toByte(), 126.toByte(), (-62).toByte(), (-127).toByte(), (-106).toByte(), (-89).toByte(), 68.toByte(),
        (-89).toByte(), (-83).toByte(), (-128).toByte(), 25.toByte(), 104.toByte(), (-102).toByte(), 79.toByte(), (-30).toByte(),
        40.toByte(), (-36).toByte(), (-62).toByte(), 56.toByte(), 123.toByte(), (-63).toByte(), 108.toByte(), (-110).toByte()
    )

    private val ENC_WINDSCRIBE_OPENVPN = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-112).toByte(), 126.toByte(), (-62).toByte(), (-127).toByte(), (-106).toByte(), (-89).toByte(), 68.toByte(),
        (-89).toByte(), (-83).toByte(), (-128).toByte(), 49.toByte(), 96.toByte(), (-75).toByte(), 70.toByte(), (-29).toByte(),
        61.toByte(), (-57).toByte(), (-55).toByte(), 3.toByte(), 57.toByte(), (-38).toByte(), 119.toByte(), (-115).toByte(),
        (-37).toByte(), 27.toByte(), 59.toByte(), (-76).toByte(), 44.toByte(), 122.toByte(), (-99).toByte()
    )

    private val ENC_WINDSCRIBE_IKEV2 = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-112).toByte(), 126.toByte(), (-62).toByte(), (-127).toByte(), (-106).toByte(), (-89).toByte(), 68.toByte(),
        (-89).toByte(), (-83).toByte(), (-128).toByte(), 49.toByte(), 102.toByte(), (-82).toByte(), 70.toByte(), (-5).toByte(),
        121.toByte(), (-24).toByte(), (-53).toByte(), 51.toByte(), 54.toByte(), (-34).toByte(), 113.toByte(), (-126).toByte(),
        (-112).toByte(), 11.toByte(), 109.toByte(), (-86).toByte()
    )

    private val ENC_NARCIC_SPOOF = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-87).toByte(), 118.toByte(), (-34).toByte(), (-122).toByte(), (-116).toByte(), (-89).toByte(), 27.toByte(),
        (-99).toByte(), (-65).toByte(), (-118).toByte(), 1.toByte(), 96.toByte(), (-93).toByte(), 124.toByte(), (-31).toByte(),
        36.toByte(), (-44).toByte(), (-52).toByte(), 57.toByte(), 49.toByte(), (-101).toByte(), 96.toByte(), (-98).toByte(),
        (-54).toByte()
    )

    private val ENC_HAMEDVPNS = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-67).toByte(), (-1).toByte(), 114.toByte(), (-80).toByte(), 87.toByte(), (-51).toByte(),
        22.toByte(), (-80).toByte(), (-122).toByte(), 99.toByte(), 11.toByte(), 26.toByte(), 87.toByte(), (-29).toByte(),
        (-52).toByte(), 48.toByte(), 102.toByte(), (-90).toByte(), (-54).toByte(), 78.toByte(), (-26).toByte(), (-97).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-113).toByte(), 20.toByte(), 39.toByte(), 62.toByte(),
        (-13).toByte(), (-54).toByte(), 38.toByte(), (-125).toByte(), (-125).toByte(), (-116).toByte(), (-86).toByte(), 87.toByte(),
        (-94).toByte(), (-31).toByte(), (-111).toByte(), 22.toByte(), 123.toByte()
    )

    private val ENC_SURFSHARK_IKEV2 = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-108).toByte(), 98.toByte(), (-34).toByte(), (-125).toByte(), (-106).toByte(), (-84).toByte(), 87.toByte(),
        (-68).toByte(), (-92).toByte(), (-70).toByte(), 7.toByte(), 100.toByte(), (-96).toByte(), 85.toByte(), (-65).toByte(),
        20.toByte(), (-37).toByte(), (-56).toByte(), 63.toByte(), 62.toByte(), (-48).toByte(), 112.toByte(), (-56).toByte(),
        (-54).toByte(), 7.toByte(), 97.toByte()
    )

    private val ENC_SURFSHARK_OVPN_TCP = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-108).toByte(), 98.toByte(), (-34).toByte(), (-125).toByte(), (-106).toByte(), (-84).toByte(), 87.toByte(),
        (-68).toByte(), (-92).toByte(), (-70).toByte(), 1.toByte(), 127.toByte(), (-96).toByte(), 77.toByte(), (-5).toByte(),
        59.toByte(), (-39).toByte(), (-8).toByte(), 40.toByte(), 54.toByte(), (-59).toByte(), 75.toByte(), (-118).toByte(),
        (-47).toByte(), 28.toByte(), 126.toByte(), (-69).toByte(), 59.toByte(), 59.toByte(), (-103).toByte(), (-114).toByte(),
        (-108).toByte(), 41.toByte()
    )

    private val ENC_SURFSHARK_OVPN_UDP = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-108).toByte(), 98.toByte(), (-34).toByte(), (-125).toByte(), (-106).toByte(), (-84).toByte(), 87.toByte(),
        (-68).toByte(), (-92).toByte(), (-70).toByte(), 1.toByte(), 127.toByte(), (-96).toByte(), 77.toByte(), (-5).toByte(),
        59.toByte(), (-39).toByte(), (-8).toByte(), 41.toByte(), 49.toByte(), (-59).toByte(), 75.toByte(), (-118).toByte(),
        (-47).toByte(), 28.toByte(), 126.toByte(), (-69).toByte(), 59.toByte(), 59.toByte(), (-103).toByte(), (-114).toByte(),
        (-108).toByte(), 41.toByte()
    )

    private val ENC_SURFSHARK_WIREGUARD = byteArrayOf(
        54.toByte(), 43.toByte(), 1.toByte(), (-114).toByte(), (-52).toByte(), 15.toByte(), (-68).toByte(), 50.toByte(),
        (-87).toByte(), 70.toByte(), (-96).toByte(), (-62).toByte(), (-62).toByte(), 76.toByte(), (-16).toByte(), 30.toByte(),
        123.toByte(), 109.toByte(), (-48).toByte(), 93.toByte(), (-86).toByte(), (-9).toByte(), 0.toByte(), 34.toByte(),
        (-27).toByte(), (-125).toByte(), 2.toByte(), (-14).toByte(), 97.toByte(), (-37).toByte(), (-73).toByte(), 73.toByte(),
        (-109).toByte(), (-112).toByte(), (-93).toByte(), (-1).toByte(), 115.toByte(), (-68).toByte(), 87.toByte(), (-33).toByte(),
        77.toByte(), (-80).toByte(), (-114).toByte(), 117.toByte(), 115.toByte(), 106.toByte(), 106.toByte(), (-9).toByte(),
        (-36).toByte(), 12.toByte(), 108.toByte(), (-83).toByte(), (-16).toByte(), 100.toByte(), (-45).toByte(), (-90).toByte(),
        (-60).toByte(), 37.toByte(), (-94).toByte(), (-102).toByte(), (-58).toByte(), 58.toByte(), 28.toByte(), 35.toByte(),
        127.toByte(), 123.toByte(), (-58).toByte(), 17.toByte(), (-110).toByte(), 20.toByte(), 58.toByte(), 51.toByte(),
        (-76).toByte(), (-108).toByte(), 98.toByte(), (-34).toByte(), (-125).toByte(), (-106).toByte(), (-84).toByte(), 87.toByte(),
        (-68).toByte(), (-92).toByte(), (-70).toByte(), 25.toByte(), 102.toByte(), (-73).toByte(), 70.toByte(), (-22).toByte(),
        62.toByte(), (-42).toByte(), (-43).toByte(), 56.toByte(), 10.toByte(), (-39).toByte(), 123.toByte(), (-123).toByte(),
        (-43).toByte(), 26.toByte(), 113.toByte(), (-16).toByte(), 53.toByte(), 102.toByte(), (-100).toByte(), (-109).toByte()
    )

    val irancellUrl: String get() = decode(ENC_IRANCELL)
    val mciUrl: String get() = decode(ENC_MCI)
    val wireguardUrl: String get() = decode(ENC_WIREGUARD)
    val windscribeWgUrl: String get() = decode(ENC_WINDSCRIBE_WG)
    val windscribeOpenvpnUrl: String get() = decode(ENC_WINDSCRIBE_OPENVPN)
    val windscribeIkev2Url: String get() = decode(ENC_WINDSCRIBE_IKEV2)
    val surfsharkIkev2Url: String get() = decode(ENC_SURFSHARK_IKEV2)
    val surfsharkOvpnTcpUrl: String get() = decode(ENC_SURFSHARK_OVPN_TCP)
    val surfsharkOvpnUdpUrl: String get() = decode(ENC_SURFSHARK_OVPN_UDP)
    val surfsharkWireguardUrl: String get() = decode(ENC_SURFSHARK_WIREGUARD)
    val spoofUrl: String get() = decode(ENC_NARCIC_SPOOF)
    val hamedvpnsUrl: String get() = decode(ENC_HAMEDVPNS)
}
