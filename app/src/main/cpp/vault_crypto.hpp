#ifndef NARCIC_VAULT_CRYPTO_HPP
#define NARCIC_VAULT_CRYPTO_HPP

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace narcic_vault {

void secure_wipe(void* ptr, size_t len) noexcept;

struct SecureBytes {
    std::vector<uint8_t> data;
    SecureBytes() = default;
    explicit SecureBytes(size_t n) : data(n, 0) {}
    SecureBytes(const SecureBytes&) = delete;
    SecureBytes& operator=(const SecureBytes&) = delete;
    SecureBytes(SecureBytes&& other) noexcept : data(std::move(other.data)) {}
    SecureBytes& operator=(SecureBytes&& other) noexcept {
        if (this != &other) {
            wipe();
            data = std::move(other.data);
        }
        return *this;
    }
    ~SecureBytes() { wipe(); }
    void wipe() noexcept {
        if (!data.empty()) {
            secure_wipe(data.data(), data.size());
            data.clear();
        }
    }
};

struct SecureString {
    std::string text;
    SecureString() = default;
    SecureString(const SecureString&) = delete;
    SecureString& operator=(const SecureString&) = delete;
    SecureString(SecureString&& other) noexcept : text(std::move(other.text)) {}
    SecureString& operator=(SecureString&& other) noexcept {
        if (this != &other) {
            wipe();
            text = std::move(other.text);
        }
        return *this;
    }
    ~SecureString() { wipe(); }
    void wipe() noexcept {
        if (!text.empty()) {
            secure_wipe(&text[0], text.size());
            text.clear();
        }
    }
};

// Compile-time string literal obfuscator so internal C++ literals never appear in .rodata.
template <size_t N, uint8_t Key, uint8_t Step>
struct ObfLiteral {
    uint8_t enc[N > 0 ? N - 1 : 1]{};
    constexpr explicit ObfLiteral(const char (&lit)[N]) noexcept {
        for (size_t i = 0; i + 1 < N; ++i) {
            const uint8_t mask = static_cast<uint8_t>((Key + i * Step + ((i * i) & 0xFF)) & 0xFF);
            enc[i] = static_cast<uint8_t>(lit[i]) ^ mask;
        }
    }
    SecureString decode() const {
        SecureString out;
        if constexpr (N > 1) {
            out.text.resize(N - 1);
            for (size_t i = 0; i + 1 < N; ++i) {
                const uint8_t mask = static_cast<uint8_t>((Key + i * Step + ((i * i) & 0xFF)) & 0xFF);
                // volatile barrier prevents constant-folding back into plaintext .rodata
                volatile uint8_t c = enc[i];
                out.text[i] = static_cast<char>(c ^ mask);
            }
        }
        return out;
    }
};

#define NV_OBF(lit)                                                                                \
    ([]() -> ::narcic_vault::SecureString {                                                        \
        constexpr uint8_t k0 = static_cast<uint8_t>(((__LINE__ * 37u) + 0x5Au) & 0xFFu);           \
        constexpr uint8_t s0 = static_cast<uint8_t>((((__LINE__ * 13u) + 0x29u) | 1u) & 0xFFu);    \
        static constexpr ::narcic_vault::ObfLiteral<sizeof(lit), k0, s0> box(lit);                 \
        return box.decode();                                                                       \
    }())

template <size_t N>
inline SecureString decode_split_string(
    const uint8_t (&share_a)[N],
    const uint8_t (&share_b)[N],
    uint8_t salt,
    uint8_t mul
) {
    SecureString out;
    out.text.resize(N);
    for (size_t i = 0; i < N; ++i) {
        volatile uint8_t a = share_a[i];
        volatile uint8_t b = share_b[i];
        const uint8_t roll = static_cast<uint8_t>((salt + i * mul + ((i * i) >> 1)) & 0xFFu);
        out.text[i] = static_cast<char>(a ^ b ^ roll);
    }
    return out;
}

template <size_t N>
inline SecureBytes decode_split_bytes(
    const uint8_t (&share_a)[N],
    const uint8_t (&share_b)[N],
    uint8_t salt,
    uint8_t mul
) {
    SecureBytes out(N);
    for (size_t i = 0; i < N; ++i) {
        volatile uint8_t a = share_a[i];
        volatile uint8_t b = share_b[i];
        const uint8_t roll = static_cast<uint8_t>((salt + i * mul + ((i * i) >> 1)) & 0xFFu);
        out.data[i] = static_cast<uint8_t>(a ^ b ^ roll);
    }
    return out;
}

template <size_t N>
inline SecureString decode_bound_string(
    const uint8_t (&share_a)[N],
    const uint8_t (&share_b)[N],
    const uint8_t (&share_c)[N],
    const uint8_t master_key[32],
    uint8_t salt,
    uint8_t mul
) {
    SecureString out;
    out.text.resize(N);
    for (size_t i = 0; i < N; ++i) {
        volatile uint8_t va = share_a[i];
        volatile uint8_t vb = share_b[i];
        volatile uint8_t vc = share_c[i];
        volatile uint8_t vm = master_key[i & 31u];
        const uint8_t rot = static_cast<uint8_t>(va ^ vb ^ vc);
        const uint8_t r = static_cast<uint8_t>((i + salt) & 7u);
        const uint8_t x = (r == 0u)
            ? rot
            : static_cast<uint8_t>((rot >> r) | (rot << (8u - r)));
        const uint8_t roll = static_cast<uint8_t>((salt + i * mul + ((i * i) >> 1)) & 0xFFu);
        out.text[i] = static_cast<char>(x ^ roll ^ vm);
    }
    return out;
}

class Sha256 {
public:
    Sha256() noexcept { init(); }
    void init() noexcept;
    void update(const uint8_t* data, size_t len) noexcept;
    void finish(uint8_t out32[32]) noexcept;
    static void hash(const uint8_t* data, size_t len, uint8_t out32[32]) noexcept;
    static std::string to_lower_hex(const uint8_t* data, size_t len);

private:
    uint32_t state_[8]{};
    uint64_t bitlen_{0};
    uint8_t buf_[64]{};
    size_t buflen_{0};
    void transform(const uint8_t block[64]) noexcept;
};

SecureString hmac_sha256_hex(
    const uint8_t* key,
    size_t key_len,
    const uint8_t* msg,
    size_t msg_len
);

bool base64_decode(const char* src, size_t len, SecureBytes& out);

bool aes256_gcm_decrypt(
    const uint8_t key32[32],
    const uint8_t iv12[12],
    const uint8_t* ct_with_tag,
    size_t ct_tag_len,
    SecureString& out_plain
);

bool parse_vault_envelope(
    const char* json,
    size_t json_len,
    int& out_v,
    std::string& out_iv_b64,
    std::string& out_d_b64
);

bool constant_time_equal(const uint8_t* a, const uint8_t* b, size_t len) noexcept;

}  // namespace narcic_vault

#endif
