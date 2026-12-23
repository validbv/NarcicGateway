#include "vault_crypto.hpp"

#include <cstring>

namespace narcic_vault {

void secure_wipe(void* ptr, size_t len) noexcept {
    if (ptr == nullptr || len == 0) return;
    volatile uint8_t* p = static_cast<volatile uint8_t*>(ptr);
    while (len--) {
        *p++ = 0;
    }
#if defined(__GNUC__) || defined(__clang__)
    __asm__ __volatile__("" : : "r"(ptr) : "memory");
#endif
}

bool constant_time_equal(const uint8_t* a, const uint8_t* b, size_t len) noexcept {
    if (a == nullptr || b == nullptr) return false;
    volatile uint8_t diff = 0;
    for (size_t i = 0; i < len; ++i) {
        diff = static_cast<uint8_t>(diff | static_cast<uint8_t>(a[i] ^ b[i]));
    }
    return diff == 0;
}

namespace {

constexpr uint32_t SHA_K[64] = {
    0x428a2f98u, 0x71374491u, 0xb5c0fbcfu, 0xe9b5dba5u, 0x3956c25bu, 0x59f111f1u, 0x923f82a4u, 0xab1c5ed5u,
    0xd807aa98u, 0x12835b01u, 0x243185beu, 0x550c7dc3u, 0x72be5d74u, 0x80deb1feu, 0x9bdc06a7u, 0xc19bf174u,
    0xe49b69c1u, 0xefbe4786u, 0x0fc19dc6u, 0x240ca1ccu, 0x2de92c6fu, 0x4a7484aau, 0x5cb0a9dcu, 0x76f988dau,
    0x983e5152u, 0xa831c66du, 0xb00327c8u, 0xbf597fc7u, 0xc6e00bf3u, 0xd5a79147u, 0x06ca6351u, 0x14292967u,
    0x27b70a85u, 0x2e1b2138u, 0x4d2c6dfcu, 0x53380d13u, 0x650a7354u, 0x766a0abbu, 0x81c2c92eu, 0x92722c85u,
    0xa2bfe8a1u, 0xa81a664bu, 0xc24b8b70u, 0xc76c51a3u, 0xd192e819u, 0xd6990624u, 0xf40e3585u, 0x106aa070u,
    0x19a4c116u, 0x1e376c08u, 0x2748774cu, 0x34b0bcb5u, 0x391c0cb3u, 0x4ed8aa4au, 0x5b9cca4fu, 0x682e6ff3u,
    0x748f82eeu, 0x78a5636fu, 0x84c87814u, 0x8cc70208u, 0x90befffau, 0xa4506cebu, 0xbef9a3f7u, 0xc67178f2u
};

inline uint32_t rotr32(uint32_t x, unsigned n) noexcept {
    return (x >> n) | (x << (32u - n));
}

constexpr uint8_t AES_SBOX[256] = {
    0x63,0x7c,0x77,0x7b,0xf2,0x6b,0x6f,0xc5,0x30,0x01,0x67,0x2b,0xfe,0xd7,0xab,0x76,
    0xca,0x82,0xc9,0x7d,0xfa,0x59,0x47,0xf0,0xad,0xd4,0xa2,0xaf,0x9c,0xa4,0x72,0xc0,
    0xb7,0xfd,0x93,0x26,0x36,0x3f,0xf7,0xcc,0x34,0xa5,0xe5,0xf1,0x71,0xd8,0x31,0x15,
    0x04,0xc7,0x23,0xc3,0x18,0x96,0x05,0x9a,0x07,0x12,0x80,0xe2,0xeb,0x27,0xb2,0x75,
    0x09,0x83,0x2c,0x1a,0x1b,0x6e,0x5a,0xa0,0x52,0x3b,0xd6,0xb3,0x29,0xe3,0x2f,0x84,
    0x53,0xd1,0x00,0xed,0x20,0xfc,0xb1,0x5b,0x6a,0xcb,0xbe,0x39,0x4a,0x4c,0x58,0xcf,
    0xd0,0xef,0xaa,0xfb,0x43,0x4d,0x33,0x85,0x45,0xf9,0x02,0x7f,0x50,0x3c,0x9f,0xa8,
    0x51,0xa3,0x40,0x8f,0x92,0x9d,0x38,0xf5,0xbc,0xb6,0xda,0x21,0x10,0xff,0xf3,0xd2,
    0xcd,0x0c,0x13,0xec,0x5f,0x97,0x44,0x17,0xc4,0xa7,0x7e,0x3d,0x64,0x5d,0x19,0x73,
    0x60,0x81,0x4f,0xdc,0x22,0x2a,0x90,0x88,0x46,0xee,0xb8,0x14,0xde,0x5e,0x0b,0xdb,
    0xe0,0x32,0x3a,0x0a,0x49,0x06,0x24,0x5c,0xc2,0xd3,0xac,0x62,0x91,0x95,0xe4,0x79,
    0xe7,0xc8,0x37,0x6d,0x8d,0xd5,0x4e,0xa9,0x6c,0x56,0xf4,0xea,0x65,0x7a,0xae,0x08,
    0xba,0x78,0x25,0x2e,0x1c,0xa6,0xb4,0xc6,0xe8,0xdd,0x74,0x1f,0x4b,0xbd,0x8b,0x8a,
    0x70,0x3e,0xb5,0x66,0x48,0x03,0xf6,0x0e,0x61,0x35,0x57,0xb9,0x86,0xc1,0x1d,0x9e,
    0xe1,0xf8,0x98,0x11,0x69,0xd9,0x8e,0x94,0x9b,0x1e,0x87,0xe9,0xce,0x55,0x28,0xdf,
    0x8c,0xa1,0x89,0x0d,0xbf,0xe6,0x42,0x68,0x41,0x99,0x2d,0x0f,0xb0,0x54,0xbb,0x16
};

inline uint8_t xtime(uint8_t x) noexcept {
    return static_cast<uint8_t>((x << 1) ^ ((x & 0x80u) ? 0x1bu : 0x00u));
}

struct Aes256Ctx {
    uint8_t rk[240]{};  // 15 * 16 bytes
    ~Aes256Ctx() { secure_wipe(rk, sizeof(rk)); }

    void set_key(const uint8_t key[32]) noexcept {
        std::memcpy(rk, key, 32);
        constexpr uint8_t RCON[8] = {0x00, 0x01, 0x02, 0x04, 0x08, 0x10, 0x20, 0x40};
        uint8_t temp[4];
        size_t i = 8;
        while (i < 60) {
            std::memcpy(temp, rk + (i - 1) * 4, 4);
            if (i % 8 == 0) {
                uint8_t k = temp[0];
                temp[0] = static_cast<uint8_t>(AES_SBOX[temp[1]] ^ RCON[i / 8]);
                temp[1] = AES_SBOX[temp[2]];
                temp[2] = AES_SBOX[temp[3]];
                temp[3] = AES_SBOX[k];
            } else if (i % 8 == 4) {
                temp[0] = AES_SBOX[temp[0]];
                temp[1] = AES_SBOX[temp[1]];
                temp[2] = AES_SBOX[temp[2]];
                temp[3] = AES_SBOX[temp[3]];
            }
            for (size_t j = 0; j < 4; ++j) {
                rk[i * 4 + j] = static_cast<uint8_t>(rk[(i - 8) * 4 + j] ^ temp[j]);
            }
            ++i;
        }
        secure_wipe(temp, sizeof(temp));
    }

    void encrypt_block(const uint8_t in[16], uint8_t out[16]) const noexcept {
        uint8_t s[16];
        for (size_t i = 0; i < 16; ++i) s[i] = static_cast<uint8_t>(in[i] ^ rk[i]);

        for (size_t round = 1; round <= 14; ++round) {
            for (size_t i = 0; i < 16; ++i) s[i] = AES_SBOX[s[i]];

            // ShiftRows (column-major layout)
            uint8_t t = s[1]; s[1] = s[5]; s[5] = s[9]; s[9] = s[13]; s[13] = t;
            t = s[2]; s[2] = s[10]; s[10] = t;
            t = s[6]; s[6] = s[14]; s[14] = t;
            t = s[15]; s[15] = s[11]; s[11] = s[7]; s[7] = s[3]; s[3] = t;

            if (round < 14) {
                for (size_t c = 0; c < 4; ++c) {
                    size_t col = c * 4;
                    uint8_t a0 = s[col], a1 = s[col + 1], a2 = s[col + 2], a3 = s[col + 3];
                    uint8_t xr = static_cast<uint8_t>(a0 ^ a1 ^ a2 ^ a3);
                    s[col]     = static_cast<uint8_t>(a0 ^ xr ^ xtime(static_cast<uint8_t>(a0 ^ a1)));
                    s[col + 1] = static_cast<uint8_t>(a1 ^ xr ^ xtime(static_cast<uint8_t>(a1 ^ a2)));
                    s[col + 2] = static_cast<uint8_t>(a2 ^ xr ^ xtime(static_cast<uint8_t>(a2 ^ a3)));
                    s[col + 3] = static_cast<uint8_t>(a3 ^ xr ^ xtime(static_cast<uint8_t>(a3 ^ a0)));
                }
            }
            const uint8_t* round_key = rk + round * 16;
            for (size_t i = 0; i < 16; ++i) s[i] = static_cast<uint8_t>(s[i] ^ round_key[i]);
        }
        std::memcpy(out, s, 16);
        secure_wipe(s, sizeof(s));
    }
};

// Constant-time GF(2^128) multiplication per NIST SP 800-38D (bit-by-bit, R = 0xE1 || 0^120)
void gf128_mul(const uint8_t X[16], const uint8_t Y[16], uint8_t out[16]) noexcept {
    uint8_t Z[16]{};
    uint8_t V[16];
    std::memcpy(V, Y, 16);

    for (size_t i = 0; i < 16; ++i) {
        uint8_t xi = X[i];
        for (int bit = 7; bit >= 0; --bit) {
            uint8_t mask = static_cast<uint8_t>(-static_cast<int8_t>((xi >> bit) & 1u));
            for (size_t k = 0; k < 16; ++k) {
                Z[k] = static_cast<uint8_t>(Z[k] ^ (V[k] & mask));
            }
            uint8_t lsb = static_cast<uint8_t>(V[15] & 1u);
            for (int k = 15; k > 0; --k) {
                V[k] = static_cast<uint8_t>((V[k] >> 1) | ((V[k - 1] & 1u) << 7));
            }
            V[0] >>= 1;
            V[0] = static_cast<uint8_t>(V[0] ^ (lsb ? 0xE1u : 0x00u));
        }
    }
    std::memcpy(out, Z, 16);
    secure_wipe(Z, sizeof(Z));
    secure_wipe(V, sizeof(V));
}

inline void inc32(uint8_t cb[16]) noexcept {
    for (int i = 15; i >= 12; --i) {
        if (++cb[i] != 0) break;
    }
}

void ghash_update_block(const uint8_t H[16], uint8_t Y[16], const uint8_t block[16]) noexcept {
    uint8_t tmp[16];
    for (size_t i = 0; i < 16; ++i) tmp[i] = static_cast<uint8_t>(Y[i] ^ block[i]);
    gf128_mul(tmp, H, Y);
    secure_wipe(tmp, sizeof(tmp));
}

inline void store_be64(uint8_t out[8], uint64_t val) noexcept {
    for (int i = 0; i < 8; ++i) {
        out[i] = static_cast<uint8_t>((val >> (56 - 8 * i)) & 0xFFu);
    }
}

int b64_val(unsigned char c) noexcept {
    if (c >= 'A' && c <= 'Z') return c - 'A';
    if (c >= 'a' && c <= 'z') return c - 'a' + 26;
    if (c >= '0' && c <= '9') return c - '0' + 52;
    if (c == '+' || c == '-') return 62;
    if (c == '/' || c == '_') return 63;
    return -1;
}

void skip_ws(const char* s, size_t len, size_t& pos) noexcept {
    while (pos < len && (s[pos] == ' ' || s[pos] == '\t' || s[pos] == '\r' || s[pos] == '\n')) {
        ++pos;
    }
}

bool read_json_string(const char* s, size_t len, size_t& pos, std::string& out) {
    skip_ws(s, len, pos);
    if (pos >= len || s[pos] != '"') return false;
    ++pos;
    out.clear();
    while (pos < len) {
        char c = s[pos++];
        if (c == '"') return true;
        if (c == '\\') {
            if (pos >= len) return false;
            char esc = s[pos++];
            switch (esc) {
                case '"': out.push_back('"'); break;
                case '\\': out.push_back('\\'); break;
                case '/': out.push_back('/'); break;
                case 'b': out.push_back('\b'); break;
                case 'f': out.push_back('\f'); break;
                case 'n': out.push_back('\n'); break;
                case 'r': out.push_back('\r'); break;
                case 't': out.push_back('\t'); break;
                case 'u': {
                    if (pos + 4 > len) return false;
                    uint32_t cp = 0;
                    for (int k = 0; k < 4; ++k) {
                        char h = s[pos++];
                        cp <<= 4;
                        if (h >= '0' && h <= '9') cp |= static_cast<uint32_t>(h - '0');
                        else if (h >= 'a' && h <= 'f') cp |= static_cast<uint32_t>(h - 'a' + 10);
                        else if (h >= 'A' && h <= 'F') cp |= static_cast<uint32_t>(h - 'A' + 10);
                        else return false;
                    }
                    if (cp < 0x80u) out.push_back(static_cast<char>(cp));
                    else if (cp < 0x800u) {
                        out.push_back(static_cast<char>(0xC0u | (cp >> 6)));
                        out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
                    } else {
                        out.push_back(static_cast<char>(0xE0u | (cp >> 12)));
                        out.push_back(static_cast<char>(0x80u | ((cp >> 6) & 0x3Fu)));
                        out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
                    }
                    break;
                }
                default: return false;
            }
        } else {
            out.push_back(c);
        }
    }
    return false;
}

bool skip_json_value(const char* s, size_t len, size_t& pos) {
    skip_ws(s, len, pos);
    if (pos >= len) return false;
    char c = s[pos];
    if (c == '"') {
        std::string scratch;
        return read_json_string(s, len, pos, scratch);
    }
    if (c == '{' || c == '[') {
        char open = c;
        char close = (c == '{') ? '}' : ']';
        int depth = 0;
        bool in_str = false;
        while (pos < len) {
            char cur = s[pos++];
            if (in_str) {
                if (cur == '\\') {
                    if (pos >= len) return false;
                    ++pos;
                } else if (cur == '"') {
                    in_str = false;
                }
            } else {
                if (cur == '"') in_str = true;
                else if (cur == open) ++depth;
                else if (cur == close) {
                    --depth;
                    if (depth == 0) return true;
                }
            }
        }
        return false;
    }
    size_t start = pos;
    while (pos < len && s[pos] != ',' && s[pos] != '}' && s[pos] != ']' &&
           s[pos] != ' ' && s[pos] != '\t' && s[pos] != '\r' && s[pos] != '\n') {
        ++pos;
    }
    return pos > start;
}

}  // namespace

void Sha256::init() noexcept {
    state_[0] = 0x6a09e667u; state_[1] = 0xbb67ae85u; state_[2] = 0x3c6ef372u; state_[3] = 0xa54ff53au;
    state_[4] = 0x510e527fu; state_[5] = 0x9b05688cu; state_[6] = 0x1f83d9abu; state_[7] = 0x5be0cd19u;
    bitlen_ = 0;
    buflen_ = 0;
    secure_wipe(buf_, sizeof(buf_));
}

void Sha256::transform(const uint8_t block[64]) noexcept {
    uint32_t w[64];
    for (int i = 0; i < 16; ++i) {
        w[i] = (static_cast<uint32_t>(block[i * 4]) << 24) |
               (static_cast<uint32_t>(block[i * 4 + 1]) << 16) |
               (static_cast<uint32_t>(block[i * 4 + 2]) << 8) |
               static_cast<uint32_t>(block[i * 4 + 3]);
    }
    for (int i = 16; i < 64; ++i) {
        uint32_t s0 = rotr32(w[i - 15], 7) ^ rotr32(w[i - 15], 18) ^ (w[i - 15] >> 3);
        uint32_t s1 = rotr32(w[i - 2], 17) ^ rotr32(w[i - 2], 19) ^ (w[i - 2] >> 10);
        w[i] = w[i - 16] + s0 + w[i - 7] + s1;
    }

    uint32_t a = state_[0], b = state_[1], c = state_[2], d = state_[3];
    uint32_t e = state_[4], f = state_[5], g = state_[6], h = state_[7];

    for (int i = 0; i < 64; ++i) {
        uint32_t S1 = rotr32(e, 6) ^ rotr32(e, 11) ^ rotr32(e, 25);
        uint32_t ch = (e & f) ^ ((~e) & g);
        uint32_t temp1 = h + S1 + ch + SHA_K[i] + w[i];
        uint32_t S0 = rotr32(a, 2) ^ rotr32(a, 13) ^ rotr32(a, 22);
        uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
        uint32_t temp2 = S0 + maj;

        h = g; g = f; f = e; e = d + temp1;
        d = c; c = b; b = a; a = temp1 + temp2;
    }

    state_[0] += a; state_[1] += b; state_[2] += c; state_[3] += d;
    state_[4] += e; state_[5] += f; state_[6] += g; state_[7] += h;
    secure_wipe(w, sizeof(w));
}

void Sha256::update(const uint8_t* data, size_t len) noexcept {
    if (data == nullptr || len == 0) return;
    bitlen_ += static_cast<uint64_t>(len) * 8ULL;
    size_t offset = 0;
    if (buflen_ > 0) {
        size_t take = 64u - buflen_;
        if (take > len) take = len;
        std::memcpy(buf_ + buflen_, data, take);
        buflen_ += take;
        offset += take;
        if (buflen_ == 64u) {
            transform(buf_);
            buflen_ = 0;
        }
    }
    while (offset + 64u <= len) {
        transform(data + offset);
        offset += 64u;
    }
    if (offset < len) {
        buflen_ = len - offset;
        std::memcpy(buf_, data + offset, buflen_);
    }
}

void Sha256::finish(uint8_t out32[32]) noexcept {
    buf_[buflen_++] = 0x80u;
    if (buflen_ > 56u) {
        while (buflen_ < 64u) buf_[buflen_++] = 0;
        transform(buf_);
        buflen_ = 0;
    }
    while (buflen_ < 56u) buf_[buflen_++] = 0;
    store_be64(buf_ + 56, bitlen_);
    transform(buf_);
    for (int i = 0; i < 8; ++i) {
        out32[i * 4]     = static_cast<uint8_t>((state_[i] >> 24) & 0xFFu);
        out32[i * 4 + 1] = static_cast<uint8_t>((state_[i] >> 16) & 0xFFu);
        out32[i * 4 + 2] = static_cast<uint8_t>((state_[i] >> 8) & 0xFFu);
        out32[i * 4 + 3] = static_cast<uint8_t>(state_[i] & 0xFFu);
    }
    secure_wipe(buf_, sizeof(buf_));
    secure_wipe(state_, sizeof(state_));
    buflen_ = 0;
    bitlen_ = 0;
}

void Sha256::hash(const uint8_t* data, size_t len, uint8_t out32[32]) noexcept {
    Sha256 ctx;
    ctx.update(data, len);
    ctx.finish(out32);
}

std::string Sha256::to_lower_hex(const uint8_t* data, size_t len) {
    static constexpr char HEX[] = "0123456789abcdef";
    std::string out;
    out.resize(len * 2u);
    for (size_t i = 0; i < len; ++i) {
        out[i * 2u] = HEX[(data[i] >> 4) & 0x0Fu];
        out[i * 2u + 1u] = HEX[data[i] & 0x0Fu];
    }
    return out;
}

SecureString hmac_sha256_hex(
    const uint8_t* key,
    size_t key_len,
    const uint8_t* msg,
    size_t msg_len
) {
    uint8_t key_block[64]{};
    if (key != nullptr && key_len > 64u) {
        Sha256::hash(key, key_len, key_block);
    } else if (key != nullptr && key_len > 0) {
        std::memcpy(key_block, key, key_len);
    }

    uint8_t ipad[64];
    uint8_t opad[64];
    for (size_t i = 0; i < 64u; ++i) {
        ipad[i] = static_cast<uint8_t>(key_block[i] ^ 0x36u);
        opad[i] = static_cast<uint8_t>(key_block[i] ^ 0x5cu);
    }

    uint8_t inner[32];
    {
        Sha256 ctx;
        ctx.update(ipad, 64u);
        if (msg != nullptr && msg_len > 0) ctx.update(msg, msg_len);
        ctx.finish(inner);
    }

    uint8_t outer[32];
    {
        Sha256 ctx;
        ctx.update(opad, 64u);
        ctx.update(inner, 32u);
        ctx.finish(outer);
    }

    SecureString out;
    out.text = Sha256::to_lower_hex(outer, 32u);

    secure_wipe(key_block, sizeof(key_block));
    secure_wipe(ipad, sizeof(ipad));
    secure_wipe(opad, sizeof(opad));
    secure_wipe(inner, sizeof(inner));
    secure_wipe(outer, sizeof(outer));
    return out;
}

bool base64_decode(const char* src, size_t len, SecureBytes& out) {
    out.wipe();
    if (src == nullptr) return false;
    uint32_t accum = 0;
    int bits = 0;
    bool seen_pad = false;
    out.data.reserve((len * 3u) / 4u + 4u);

    for (size_t i = 0; i < len; ++i) {
        unsigned char c = static_cast<unsigned char>(src[i]);
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') continue;
        if (c == '=') {
            seen_pad = true;
            continue;
        }
        if (seen_pad) {
            out.wipe();
            return false;
        }
        int v = b64_val(c);
        if (v < 0) {
            out.wipe();
            return false;
        }
        accum = (accum << 6) | static_cast<uint32_t>(v);
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            out.data.push_back(static_cast<uint8_t>((accum >> bits) & 0xFFu));
        }
    }
    if (bits >= 6) {
        out.wipe();
        return false;
    }
    return true;
}

bool aes256_gcm_decrypt(
    const uint8_t key32[32],
    const uint8_t iv12[12],
    const uint8_t* ct_with_tag,
    size_t ct_tag_len,
    SecureString& out_plain
) {
    out_plain.wipe();
    if (key32 == nullptr || iv12 == nullptr || ct_with_tag == nullptr || ct_tag_len < 16u) {
        return false;
    }
    const size_t ct_len = ct_tag_len - 16u;
    const uint8_t* tag = ct_with_tag + ct_len;

    Aes256Ctx aes;
    aes.set_key(key32);

    uint8_t H[16]{};
    uint8_t zero[16]{};
    aes.encrypt_block(zero, H);

    uint8_t j0[16];
    std::memcpy(j0, iv12, 12u);
    j0[12] = 0; j0[13] = 0; j0[14] = 0; j0[15] = 1;

    uint8_t s_tag[16]{};
    aes.encrypt_block(j0, s_tag);

    // GHASH over ciphertext (AAD is empty)
    uint8_t Y[16]{};
    size_t full_blocks = ct_len / 16u;
    for (size_t b = 0; b < full_blocks; ++b) {
        ghash_update_block(H, Y, ct_with_tag + b * 16u);
    }
    size_t rem = ct_len % 16u;
    if (rem > 0) {
        uint8_t pad[16]{};
        std::memcpy(pad, ct_with_tag + full_blocks * 16u, rem);
        ghash_update_block(H, Y, pad);
        secure_wipe(pad, sizeof(pad));
    }
    uint8_t len_block[16]{};
    store_be64(len_block + 8, static_cast<uint64_t>(ct_len) * 8ULL);
    ghash_update_block(H, Y, len_block);

    uint8_t expected_tag[16];
    for (size_t i = 0; i < 16u; ++i) {
        expected_tag[i] = static_cast<uint8_t>(Y[i] ^ s_tag[i]);
    }

    const bool tag_ok = constant_time_equal(expected_tag, tag, 16u);
    secure_wipe(H, sizeof(H));
    secure_wipe(s_tag, sizeof(s_tag));
    secure_wipe(Y, sizeof(Y));
    secure_wipe(len_block, sizeof(len_block));
    secure_wipe(expected_tag, sizeof(expected_tag));

    if (!tag_ok) {
        secure_wipe(j0, sizeof(j0));
        return false;
    }

    // Tag verified; decrypt ciphertext via GCTR starting at inc32(J0)
    out_plain.text.resize(ct_len);
    uint8_t ctr[16];
    std::memcpy(ctr, j0, 16u);
    uint8_t keystream[16]{};
    size_t off = 0;
    while (off < ct_len) {
        inc32(ctr);
        aes.encrypt_block(ctr, keystream);
        size_t chunk = ct_len - off;
        if (chunk > 16u) chunk = 16u;
        for (size_t i = 0; i < chunk; ++i) {
            out_plain.text[off + i] = static_cast<char>(ct_with_tag[off + i] ^ keystream[i]);
        }
        off += chunk;
    }

    secure_wipe(j0, sizeof(j0));
    secure_wipe(ctr, sizeof(ctr));
    secure_wipe(keystream, sizeof(keystream));
    return true;
}

bool parse_vault_envelope(
    const char* json,
    size_t json_len,
    int& out_v,
    std::string& out_iv_b64,
    std::string& out_d_b64
) {
    out_v = -1;
    out_iv_b64.clear();
    out_d_b64.clear();
    if (json == nullptr || json_len == 0) return false;

    size_t pos = 0;
    skip_ws(json, json_len, pos);
    if (pos >= json_len || json[pos] != '{') return false;
    ++pos;

    bool has_v = false, has_iv = false, has_d = false;
    std::string key;
    while (pos < json_len) {
        skip_ws(json, json_len, pos);
        if (pos < json_len && json[pos] == '}') {
            ++pos;
            return has_v && has_iv && has_d;
        }
        if (!read_json_string(json, json_len, pos, key)) return false;
        skip_ws(json, json_len, pos);
        if (pos >= json_len || json[pos] != ':') return false;
        ++pos;
        skip_ws(json, json_len, pos);

        if (key == "v") {
            if (pos >= json_len || json[pos] < '0' || json[pos] > '9') return false;
            int val = 0;
            while (pos < json_len && json[pos] >= '0' && json[pos] <= '9') {
                val = val * 10 + (json[pos++] - '0');
            }
            out_v = val;
            has_v = true;
        } else if (key == "iv") {
            if (!read_json_string(json, json_len, pos, out_iv_b64)) return false;
            has_iv = true;
        } else if (key == "d") {
            if (!read_json_string(json, json_len, pos, out_d_b64)) return false;
            has_d = true;
        } else {
            if (!skip_json_value(json, json_len, pos)) return false;
        }

        skip_ws(json, json_len, pos);
        if (pos < json_len && json[pos] == ',') {
            ++pos;
        } else if (pos < json_len && json[pos] == '}') {
            ++pos;
            return has_v && has_iv && has_d;
        } else {
            return false;
        }
    }
    return false;
}

}  // namespace narcic_vault
