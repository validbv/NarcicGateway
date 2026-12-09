#include <jni.h>
#include <android/log.h>
#include <cctype>
#include <cstdlib>
#include <ctime>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#include "vault_crypto.hpp"
#include "vault_secrets.generated.hpp"

namespace {

using namespace narcic_vault;

template <typename T>
struct JniRef {
    JNIEnv* env;
    T ref;
    JniRef(JNIEnv* e, T r) noexcept : env(e), ref(r) {}
    JniRef(const JniRef&) = delete;
    JniRef& operator=(const JniRef&) = delete;
    ~JniRef() {
        if (ref != nullptr && env != nullptr) {
            env->DeleteLocalRef(ref);
        }
    }
    T get() const noexcept { return ref; }
    explicit operator bool() const noexcept { return ref != nullptr; }
};

inline bool clear_exc(JNIEnv* env) noexcept {
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return true;
    }
    return false;
}

bool read_jstring_utf(JNIEnv* env, jstring jstr, SecureString& out) {
    out.wipe();
    if (jstr == nullptr) return false;
    const jsize utf_len = env->GetStringUTFLength(jstr);
    if (clear_exc(env) || utf_len < 0) return false;
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    if (clear_exc(env) || chars == nullptr) return false;
    out.text.assign(chars, static_cast<size_t>(utf_len));
    env->ReleaseStringUTFChars(jstr, chars);
    return !clear_exc(env);
}

bool has_ptrace_tracer() noexcept {
    FILE* f = std::fopen(NV_OBF("/proc/self/status").text.c_str(), "r");
    if (f == nullptr) return false;
    const SecureString prefix = NV_OBF("TracerPid:");
    char line[256]{};
    bool traced = false;
    while (std::fgets(line, sizeof(line), f) != nullptr) {
        if (std::strncmp(line, prefix.text.c_str(), prefix.text.size()) == 0) {
            const long pid = std::strtol(line + prefix.text.size(), nullptr, 10);
            if (pid > 0) traced = true;
            break;
        }
    }
    secure_wipe(line, sizeof(line));
    std::fclose(f);
    return traced;
}

bool has_hook_framework() noexcept {
    FILE* f = std::fopen(NV_OBF("/proc/self/maps").text.c_str(), "r");
    if (f == nullptr) return false;

    const SecureString markers[] = {
        NV_OBF("frida-agent"),
        NV_OBF("frida-gadget"),
        NV_OBF("gum-js-loop"),
        NV_OBF("re.frida.server"),
        NV_OBF("xposed_bridge"),
        NV_OBF("liblspd"),
        NV_OBF("lsposed"),
        NV_OBF("edxposed"),
        NV_OBF("libsubstrate"),
    };

    char line[512]{};
    bool found = false;
    while (!found && std::fgets(line, sizeof(line), f) != nullptr) {
        for (size_t i = 0; i < sizeof(line) && line[i] != '\0'; ++i) {
            line[i] = static_cast<char>(std::tolower(static_cast<unsigned char>(line[i])));
        }
        for (const auto& m : markers) {
            if (std::strstr(line, m.text.c_str()) != nullptr) {
                found = true;
                break;
            }
        }
    }
    secure_wipe(line, sizeof(line));
    std::fclose(f);
    return found;
}

bool is_debuggable_app(JNIEnv* env, jobject context) {
#if !defined(NDEBUG)
    (void)env;
    (void)context;
    return false;
#else
    JniRef<jclass> ctx_cls(env, env->GetObjectClass(context));
    if (clear_exc(env) || !ctx_cls) return true;
    jmethodID get_app_info = env->GetMethodID(
        ctx_cls.get(),
        NV_OBF("getApplicationInfo").text.c_str(),
        NV_OBF("()Landroid/content/pm/ApplicationInfo;").text.c_str()
    );
    if (clear_exc(env) || get_app_info == nullptr) return true;
    JniRef<jobject> app_info(env, env->CallObjectMethod(context, get_app_info));
    if (clear_exc(env) || !app_info) return true;
    JniRef<jclass> ai_cls(env, env->FindClass(NV_OBF("android/content/pm/ApplicationInfo").text.c_str()));
    if (clear_exc(env) || !ai_cls) return true;
    jfieldID flags_fld = env->GetFieldID(ai_cls.get(), NV_OBF("flags").text.c_str(), "I");
    if (clear_exc(env) || flags_fld == nullptr) return true;
    const jint flags = env->GetIntField(app_info.get(), flags_fld);
    if (clear_exc(env)) return true;
    constexpr jint kFlagDebuggable = 0x2;
    return (flags & kFlagDebuggable) != 0;
#endif
}

bool unwrap_master_key_for_cert(
    const uint8_t cert_digest[32],
    const uint8_t pkg_digest[32],
    uint8_t out_master_key[32]
) noexcept {
#if VAULT_CFG_ENABLED
    // VAULT_ALLOWED_CERT_COUNT is a constexpr, not a macro: writing it inside #if would
    // evaluate to 0 and compile this function away, so every certificate would be rejected.
    bool matched = false;
    uint8_t candidate_tag[32]{};
    uint8_t unwrap_mask[32]{};
    for (size_t idx = 0; idx < VAULT_ALLOWED_CERT_COUNT; ++idx) {
        const VaultBoundCert& entry = VAULT_ALLOWED_CERTS[idx];
        Sha256 h_tag;
        h_tag.update(entry.tag_salt, 16u);
        h_tag.update(cert_digest, 32u);
        h_tag.update(pkg_digest, 32u);
        h_tag.finish(candidate_tag);

        if (constant_time_equal(candidate_tag, entry.cert_tag, 32u)) {
            Sha256 h_key;
            h_key.update(entry.unwrap_salt, 16u);
            h_key.update(cert_digest, 32u);
            h_key.update(pkg_digest, 32u);
            h_key.finish(unwrap_mask);
            for (size_t j = 0; j < 32u; ++j) {
                volatile uint8_t u = entry.unwrap[j];
                out_master_key[j] = static_cast<uint8_t>(u ^ unwrap_mask[j]);
            }
            matched = true;
        }
    }
    secure_wipe(candidate_tag, sizeof(candidate_tag));
    secure_wipe(unwrap_mask, sizeof(unwrap_mask));
    return matched;
#else
    (void)cert_digest;
    (void)pkg_digest;
    (void)out_master_key;
    return false;
#endif
}

bool check_signature_array(
    JNIEnv* env,
    jobjectArray sig_array,
    const uint8_t pkg_digest[32],
    uint8_t out_master_key[32]
) {
    if (sig_array == nullptr) return false;
    const jsize count = env->GetArrayLength(sig_array);
    if (clear_exc(env) || count <= 0) return false;

    JniRef<jclass> sig_cls(env, env->FindClass(NV_OBF("android/content/pm/Signature").text.c_str()));
    if (clear_exc(env) || !sig_cls) return false;
    jmethodID to_byte_arr = env->GetMethodID(
        sig_cls.get(),
        NV_OBF("toByteArray").text.c_str(),
        NV_OBF("()[B").text.c_str()
    );
    if (clear_exc(env) || to_byte_arr == nullptr) return false;

    for (jsize i = 0; i < count; ++i) {
        JniRef<jobject> sig_obj(env, env->GetObjectArrayElement(sig_array, i));
        if (clear_exc(env) || !sig_obj) continue;
        JniRef<jbyteArray> raw_arr(
            env,
            static_cast<jbyteArray>(env->CallObjectMethod(sig_obj.get(), to_byte_arr))
        );
        if (clear_exc(env) || !raw_arr) continue;

        const jsize len = env->GetArrayLength(raw_arr.get());
        if (clear_exc(env) || len <= 0) continue;
        jbyte* ptr = env->GetByteArrayElements(raw_arr.get(), nullptr);
        if (clear_exc(env) || ptr == nullptr) continue;

        uint8_t digest[32]{};
        Sha256::hash(reinterpret_cast<const uint8_t*>(ptr), static_cast<size_t>(len), digest);
        env->ReleaseByteArrayElements(raw_arr.get(), ptr, JNI_ABORT);

        uint8_t candidate_key[32]{};
        const bool ok = unwrap_master_key_for_cert(digest, pkg_digest, candidate_key);
        if (!ok) {
            // Diagnostic only: the certificate digest is public data (it is printed by
            // `apksigner verify --print-certs`), and knowing which signer the installed APK
            // carries is the only way to explain a CERT rejection.
            const std::string hex = Sha256::to_lower_hex(digest, sizeof(digest));
            __android_log_print(
                ANDROID_LOG_WARN,
                "NarcicVault",
                "signer sha256 %s is not bound to this build",
                hex.c_str()
            );
        }
        secure_wipe(digest, sizeof(digest));
        if (ok) {
            // Signer lists can carry a rotated or extra certificate (apksigner re-signing, key
            // lineage). One allowed certificate is enough: the extra ones never gain access,
            // because only the matching entry unwraps the master key.
            std::memcpy(out_master_key, candidate_key, 32u);
            secure_wipe(candidate_key, sizeof(candidate_key));
            return true;
        }
        secure_wipe(candidate_key, sizeof(candidate_key));
    }
    secure_wipe(out_master_key, 32u);
    return false;
}

bool verify_apk_identity(
    JNIEnv* env,
    jobject context,
    uint8_t out_master_key[32],
    const char*& out_reason
) {
#if !VAULT_CFG_ENABLED
    (void)env;
    (void)context;
    out_reason = "DISABLED";
    secure_wipe(out_master_key, 32u);
    return false;
#else
    out_reason = "SEC";
    if (context == nullptr) { out_reason = "CTX"; return false; }
    if (has_ptrace_tracer()) { out_reason = "TRACE"; return false; }
    if (has_hook_framework()) { out_reason = "HOOK"; return false; }
    if (is_debuggable_app(env, context)) { out_reason = "DBG"; return false; }

    JniRef<jclass> ctx_cls(env, env->GetObjectClass(context));
    if (clear_exc(env) || !ctx_cls) return false;

    jmethodID get_pkg = env->GetMethodID(
        ctx_cls.get(),
        NV_OBF("getPackageName").text.c_str(),
        NV_OBF("()Ljava/lang/String;").text.c_str()
    );
    jmethodID get_pm = env->GetMethodID(
        ctx_cls.get(),
        NV_OBF("getPackageManager").text.c_str(),
        NV_OBF("()Landroid/content/pm/PackageManager;").text.c_str()
    );
    if (clear_exc(env) || get_pkg == nullptr || get_pm == nullptr) return false;

    JniRef<jstring> jpkg(env, static_cast<jstring>(env->CallObjectMethod(context, get_pkg)));
    if (clear_exc(env) || !jpkg) return false;

    uint8_t pkg_digest[32]{};
    {
        SecureString actual_pkg;
        if (!read_jstring_utf(env, jpkg.get(), actual_pkg)) return false;
        SecureString expected_pkg = NV_OBF("com.narcic.getway");
        if (actual_pkg.text.size() != expected_pkg.text.size() ||
            !constant_time_equal(
                reinterpret_cast<const uint8_t*>(actual_pkg.text.data()),
                reinterpret_cast<const uint8_t*>(expected_pkg.text.data()),
                expected_pkg.text.size()
            )) {
            out_reason = "PKG";
            return false;
        }
        Sha256::hash(
            reinterpret_cast<const uint8_t*>(actual_pkg.text.data()),
            actual_pkg.text.size(),
            pkg_digest
        );
    }

    JniRef<jobject> pm(env, env->CallObjectMethod(context, get_pm));
    if (clear_exc(env) || !pm) {
        secure_wipe(pkg_digest, sizeof(pkg_digest));
        return false;
    }

    JniRef<jclass> ver_cls(env, env->FindClass(NV_OBF("android/os/Build$VERSION").text.c_str()));
    if (clear_exc(env) || !ver_cls) {
        secure_wipe(pkg_digest, sizeof(pkg_digest));
        return false;
    }
    jfieldID sdk_fld = env->GetStaticFieldID(ver_cls.get(), NV_OBF("SDK_INT").text.c_str(), "I");
    if (clear_exc(env) || sdk_fld == nullptr) {
        secure_wipe(pkg_digest, sizeof(pkg_digest));
        return false;
    }
    const jint sdk_int = env->GetStaticIntField(ver_cls.get(), sdk_fld);
    if (clear_exc(env)) {
        secure_wipe(pkg_digest, sizeof(pkg_digest));
        return false;
    }

    JniRef<jclass> pm_cls(env, env->FindClass(NV_OBF("android/content/pm/PackageManager").text.c_str()));
    if (clear_exc(env) || !pm_cls) {
        secure_wipe(pkg_digest, sizeof(pkg_digest));
        return false;
    }
    jmethodID get_pkg_info = env->GetMethodID(
        pm_cls.get(),
        NV_OBF("getPackageInfo").text.c_str(),
        NV_OBF("(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;").text.c_str()
    );
    if (clear_exc(env) || get_pkg_info == nullptr) {
        secure_wipe(pkg_digest, sizeof(pkg_digest));
        return false;
    }

    JniRef<jclass> pkg_info_cls(env, env->FindClass(NV_OBF("android/content/pm/PackageInfo").text.c_str()));
    if (clear_exc(env) || !pkg_info_cls) {
        secure_wipe(pkg_digest, sizeof(pkg_digest));
        return false;
    }

    bool verified = false;
    if (sdk_int >= 28) {
        constexpr jint kGetSigningCertificates = 0x08000000;
        JniRef<jobject> pkg_info(
            env,
            env->CallObjectMethod(pm.get(), get_pkg_info, jpkg.get(), kGetSigningCertificates)
        );
        if (!clear_exc(env) && pkg_info) {
            jfieldID signing_info_fld = env->GetFieldID(
                pkg_info_cls.get(),
                NV_OBF("signingInfo").text.c_str(),
                NV_OBF("Landroid/content/pm/SigningInfo;").text.c_str()
            );
            if (!clear_exc(env) && signing_info_fld != nullptr) {
                JniRef<jobject> signing_info(env, env->GetObjectField(pkg_info.get(), signing_info_fld));
                if (!clear_exc(env) && signing_info) {
                    JniRef<jclass> si_cls(env, env->FindClass(NV_OBF("android/content/pm/SigningInfo").text.c_str()));
                    if (!clear_exc(env) && si_cls) {
                        // The installer reports the signers of the APK that is actually on the device.
                        // A v2/v3 rotation or an apksigner re-sign (as the release pipeline does) can
                        // leave several certificates here, and a key rotation moves the current one,
                        // so try the current signers first and then the certificate history before
                        // declaring the install untrusted.
                        SecureString current_name = NV_OBF("getApkContentsSigners");
                        SecureString history_name = NV_OBF("getSigningCertificateHistory");
                        SecureString signer_sig = NV_OBF("()[Landroid/content/pm/Signature;");
                        const SecureString* attempts[] = {&current_name, &history_name};
                        for (const SecureString* attempt : attempts) {
                            if (verified) break;
                            jmethodID method = env->GetMethodID(
                                si_cls.get(),
                                attempt->text.c_str(),
                                signer_sig.text.c_str()
                            );
                            if (clear_exc(env) || method == nullptr) continue;
                            JniRef<jobjectArray> signers(
                                env,
                                static_cast<jobjectArray>(env->CallObjectMethod(signing_info.get(), method))
                            );
                            if (clear_exc(env) || !signers) continue;
                            verified = check_signature_array(env, signers.get(), pkg_digest, out_master_key);
                        }
                        current_name.wipe();
                        history_name.wipe();
                        signer_sig.wipe();
                    }
                }
            }
        }
    } else {
        constexpr jint kGetSignatures = 0x00000040;
        JniRef<jobject> pkg_info(
            env,
            env->CallObjectMethod(pm.get(), get_pkg_info, jpkg.get(), kGetSignatures)
        );
        if (!clear_exc(env) && pkg_info) {
            jfieldID sigs_fld = env->GetFieldID(
                pkg_info_cls.get(),
                NV_OBF("signatures").text.c_str(),
                NV_OBF("[Landroid/content/pm/Signature;").text.c_str()
            );
            if (!clear_exc(env) && sigs_fld != nullptr) {
                JniRef<jobjectArray> signers(
                    env,
                    static_cast<jobjectArray>(env->GetObjectField(pkg_info.get(), sigs_fld))
                );
                if (!clear_exc(env) && signers) {
                    verified = check_signature_array(env, signers.get(), pkg_digest, out_master_key);
                }
            }
        }
    }

    secure_wipe(pkg_digest, sizeof(pkg_digest));
    if (!verified) {
        out_reason = "CERT";
        secure_wipe(out_master_key, 32u);
    }
    return verified;
#endif
}

jobject create_system_ssl_socket_factory(JNIEnv* env) {
    JniRef<jclass> ks_cls(env, env->FindClass(NV_OBF("java/security/KeyStore").text.c_str()));
    if (clear_exc(env) || !ks_cls) return nullptr;
    jmethodID ks_get_inst = env->GetStaticMethodID(
        ks_cls.get(),
        NV_OBF("getInstance").text.c_str(),
        NV_OBF("(Ljava/lang/String;)Ljava/security/KeyStore;").text.c_str()
    );
    jmethodID ks_get_def = env->GetStaticMethodID(
        ks_cls.get(),
        NV_OBF("getDefaultType").text.c_str(),
        NV_OBF("()Ljava/lang/String;").text.c_str()
    );
    jmethodID ks_load = env->GetMethodID(
        ks_cls.get(),
        NV_OBF("load").text.c_str(),
        NV_OBF("(Ljava/io/InputStream;[C)V").text.c_str()
    );
    jmethodID ks_aliases = env->GetMethodID(
        ks_cls.get(),
        NV_OBF("aliases").text.c_str(),
        NV_OBF("()Ljava/util/Enumeration;").text.c_str()
    );
    jmethodID ks_get_cert = env->GetMethodID(
        ks_cls.get(),
        NV_OBF("getCertificate").text.c_str(),
        NV_OBF("(Ljava/lang/String;)Ljava/security/cert/Certificate;").text.c_str()
    );
    jmethodID ks_set_cert = env->GetMethodID(
        ks_cls.get(),
        NV_OBF("setCertificateEntry").text.c_str(),
        NV_OBF("(Ljava/lang/String;Ljava/security/cert/Certificate;)V").text.c_str()
    );
    if (clear_exc(env) || !ks_get_inst || !ks_get_def || !ks_load || !ks_aliases || !ks_get_cert || !ks_set_cert) {
        return nullptr;
    }

    JniRef<jstring> jandroid_store(env, env->NewStringUTF(NV_OBF("AndroidCAStore").text.c_str()));
    if (clear_exc(env) || !jandroid_store) return nullptr;
    JniRef<jobject> sys_ks(env, env->CallStaticObjectMethod(ks_cls.get(), ks_get_inst, jandroid_store.get()));
    if (clear_exc(env) || !sys_ks) return nullptr;
    env->CallVoidMethod(sys_ks.get(), ks_load, nullptr, nullptr);
    if (clear_exc(env)) return nullptr;

    JniRef<jstring> jdef_type(env, static_cast<jstring>(env->CallStaticObjectMethod(ks_cls.get(), ks_get_def)));
    if (clear_exc(env) || !jdef_type) return nullptr;
    JniRef<jobject> filtered_ks(env, env->CallStaticObjectMethod(ks_cls.get(), ks_get_inst, jdef_type.get()));
    if (clear_exc(env) || !filtered_ks) return nullptr;
    env->CallVoidMethod(filtered_ks.get(), ks_load, nullptr, nullptr);
    if (clear_exc(env)) return nullptr;

    JniRef<jobject> aliases_enum(env, env->CallObjectMethod(sys_ks.get(), ks_aliases));
    if (clear_exc(env) || !aliases_enum) return nullptr;

    JniRef<jclass> enum_cls(env, env->FindClass(NV_OBF("java/util/Enumeration").text.c_str()));
    if (clear_exc(env) || !enum_cls) return nullptr;
    jmethodID enum_has_more = env->GetMethodID(enum_cls.get(), NV_OBF("hasMoreElements").text.c_str(), "()Z");
    jmethodID enum_next = env->GetMethodID(enum_cls.get(), NV_OBF("nextElement").text.c_str(), NV_OBF("()Ljava/lang/Object;").text.c_str());
    if (clear_exc(env) || !enum_has_more || !enum_next) return nullptr;

    const SecureString user_prefix = NV_OBF("user:");
    size_t copied_certs = 0;
    while (env->CallBooleanMethod(aliases_enum.get(), enum_has_more) == JNI_TRUE) {
        if (clear_exc(env)) return nullptr;
        JniRef<jstring> jalias(env, static_cast<jstring>(env->CallObjectMethod(aliases_enum.get(), enum_next)));
        if (clear_exc(env) || !jalias) continue;

        SecureString alias_str;
        if (!read_jstring_utf(env, jalias.get(), alias_str)) continue;
        if (alias_str.text.size() >= user_prefix.text.size() &&
            std::strncmp(alias_str.text.c_str(), user_prefix.text.c_str(), user_prefix.text.size()) == 0) {
            continue;
        }

        JniRef<jobject> cert(env, env->CallObjectMethod(sys_ks.get(), ks_get_cert, jalias.get()));
        if (clear_exc(env) || !cert) continue;
        env->CallVoidMethod(filtered_ks.get(), ks_set_cert, jalias.get(), cert.get());
        if (clear_exc(env)) continue;
        ++copied_certs;
    }
    if (clear_exc(env) || copied_certs == 0) return nullptr;

    JniRef<jclass> tmf_cls(env, env->FindClass(NV_OBF("javax/net/ssl/TrustManagerFactory").text.c_str()));
    if (clear_exc(env) || !tmf_cls) return nullptr;
    jmethodID tmf_get_def = env->GetStaticMethodID(tmf_cls.get(), NV_OBF("getDefaultAlgorithm").text.c_str(), NV_OBF("()Ljava/lang/String;").text.c_str());
    jmethodID tmf_get_inst = env->GetStaticMethodID(tmf_cls.get(), NV_OBF("getInstance").text.c_str(), NV_OBF("(Ljava/lang/String;)Ljavax/net/ssl/TrustManagerFactory;").text.c_str());
    jmethodID tmf_init = env->GetMethodID(tmf_cls.get(), NV_OBF("init").text.c_str(), NV_OBF("(Ljava/security/KeyStore;)V").text.c_str());
    jmethodID tmf_get_tms = env->GetMethodID(tmf_cls.get(), NV_OBF("getTrustManagers").text.c_str(), NV_OBF("()[Ljavax/net/ssl/TrustManager;").text.c_str());
    if (clear_exc(env) || !tmf_get_def || !tmf_get_inst || !tmf_init || !tmf_get_tms) return nullptr;

    JniRef<jstring> jalg(env, static_cast<jstring>(env->CallStaticObjectMethod(tmf_cls.get(), tmf_get_def)));
    if (clear_exc(env) || !jalg) return nullptr;
    JniRef<jobject> tmf(env, env->CallStaticObjectMethod(tmf_cls.get(), tmf_get_inst, jalg.get()));
    if (clear_exc(env) || !tmf) return nullptr;
    env->CallVoidMethod(tmf.get(), tmf_init, filtered_ks.get());
    if (clear_exc(env)) return nullptr;
    JniRef<jobjectArray> tms(env, static_cast<jobjectArray>(env->CallObjectMethod(tmf.get(), tmf_get_tms)));
    if (clear_exc(env) || !tms) return nullptr;

    JniRef<jclass> ssl_cls(env, env->FindClass(NV_OBF("javax/net/ssl/SSLContext").text.c_str()));
    if (clear_exc(env) || !ssl_cls) return nullptr;
    jmethodID ssl_get_inst = env->GetStaticMethodID(ssl_cls.get(), NV_OBF("getInstance").text.c_str(), NV_OBF("(Ljava/lang/String;)Ljavax/net/ssl/SSLContext;").text.c_str());
    jmethodID ssl_init = env->GetMethodID(ssl_cls.get(), NV_OBF("init").text.c_str(), NV_OBF("([Ljavax/net/ssl/KeyManager;[Ljavax/net/ssl/TrustManager;Ljava/security/SecureRandom;)V").text.c_str());
    jmethodID ssl_get_sf = env->GetMethodID(ssl_cls.get(), NV_OBF("getSocketFactory").text.c_str(), NV_OBF("()Ljavax/net/ssl/SSLSocketFactory;").text.c_str());
    if (clear_exc(env) || !ssl_get_inst || !ssl_init || !ssl_get_sf) return nullptr;

    JniRef<jstring> jtls(env, env->NewStringUTF(NV_OBF("TLS").text.c_str()));
    if (clear_exc(env) || !jtls) return nullptr;
    JniRef<jobject> ssl_ctx(env, env->CallStaticObjectMethod(ssl_cls.get(), ssl_get_inst, jtls.get()));
    if (clear_exc(env) || !ssl_ctx) return nullptr;
    env->CallVoidMethod(ssl_ctx.get(), ssl_init, nullptr, tms.get(), nullptr);
    if (clear_exc(env)) return nullptr;
    jobject sock_factory = env->CallObjectMethod(ssl_ctx.get(), ssl_get_sf);
    if (clear_exc(env) || sock_factory == nullptr) return nullptr;
    return sock_factory;
}

bool apply_system_only_tls(JNIEnv* env, jobject https_conn) {
    JniRef<jobject> sock_factory(env, create_system_ssl_socket_factory(env));
    if (!sock_factory) return false;

    JniRef<jclass> https_cls(env, env->FindClass(NV_OBF("javax/net/ssl/HttpsURLConnection").text.c_str()));
    if (clear_exc(env) || !https_cls) return false;
    jmethodID set_sf = env->GetMethodID(https_cls.get(), NV_OBF("setSSLSocketFactory").text.c_str(), NV_OBF("(Ljavax/net/ssl/SSLSocketFactory;)V").text.c_str());
    if (clear_exc(env) || !set_sf) return false;
    env->CallVoidMethod(https_conn, set_sf, sock_factory.get());
    return !clear_exc(env);
}

bool set_req_prop(
    JNIEnv* env,
    jobject conn,
    jmethodID set_prop_mid,
    const char* key,
    const char* val
) {
    JniRef<jstring> jk(env, env->NewStringUTF(key));
    JniRef<jstring> jv(env, env->NewStringUTF(val));
    if (clear_exc(env) || !jk || !jv) return false;
    env->CallVoidMethod(conn, set_prop_mid, jk.get(), jv.get());
    return !clear_exc(env);
}

bool http_post_vault_with_proxy(
    JNIEnv* env,
    jobject url_obj,
    jmethodID open_conn_proxy,
    jobject proxy_obj,
    const SecureString& ts_str,
    const SecureString& sig_hex,
    int& out_http_code,
    bool& out_tls_fail,
    SecureString& out_body
) {
    out_http_code = 0;
    out_tls_fail = false;
    out_body.wipe();

    JniRef<jobject> conn(env, env->CallObjectMethod(url_obj, open_conn_proxy, proxy_obj));
    if (clear_exc(env) || !conn) return false;

    JniRef<jclass> https_cls(env, env->FindClass(NV_OBF("javax/net/ssl/HttpsURLConnection").text.c_str()));
    if (clear_exc(env) || !https_cls || !env->IsInstanceOf(conn.get(), https_cls.get())) return false;

    jmethodID set_method = env->GetMethodID(https_cls.get(), NV_OBF("setRequestMethod").text.c_str(), NV_OBF("(Ljava/lang/String;)V").text.c_str());
    jmethodID set_conn_to = env->GetMethodID(https_cls.get(), NV_OBF("setConnectTimeout").text.c_str(), "(I)V");
    jmethodID set_read_to = env->GetMethodID(https_cls.get(), NV_OBF("setReadTimeout").text.c_str(), "(I)V");
    jmethodID set_do_out = env->GetMethodID(https_cls.get(), NV_OBF("setDoOutput").text.c_str(), "(Z)V");
    jmethodID set_use_cache = env->GetMethodID(https_cls.get(), NV_OBF("setUseCaches").text.c_str(), "(Z)V");
    jmethodID set_redirects = env->GetMethodID(https_cls.get(), NV_OBF("setInstanceFollowRedirects").text.c_str(), "(Z)V");
    jmethodID set_prop = env->GetMethodID(https_cls.get(), NV_OBF("setRequestProperty").text.c_str(), NV_OBF("(Ljava/lang/String;Ljava/lang/String;)V").text.c_str());
    jmethodID get_out = env->GetMethodID(https_cls.get(), NV_OBF("getOutputStream").text.c_str(), NV_OBF("()Ljava/io/OutputStream;").text.c_str());
    jmethodID get_code = env->GetMethodID(https_cls.get(), NV_OBF("getResponseCode").text.c_str(), "()I");
    jmethodID get_in = env->GetMethodID(https_cls.get(), NV_OBF("getInputStream").text.c_str(), NV_OBF("()Ljava/io/InputStream;").text.c_str());
    jmethodID disconnect_mid = env->GetMethodID(https_cls.get(), NV_OBF("disconnect").text.c_str(), "()V");
    if (clear_exc(env) || !set_method || !set_conn_to || !set_read_to || !set_do_out ||
        !set_use_cache || !set_redirects || !set_prop || !get_out || !get_code || !get_in || !disconnect_mid) {
        return false;
    }

    auto disconnect_guard = [&]() {
        clear_exc(env);
        env->CallVoidMethod(conn.get(), disconnect_mid);
        clear_exc(env);
    };

    if (!apply_system_only_tls(env, conn.get())) {
        out_tls_fail = true;
        disconnect_guard();
        return false;
    }

    {
        JniRef<jstring> jpost(env, env->NewStringUTF(NV_OBF("POST").text.c_str()));
        env->CallVoidMethod(conn.get(), set_method, jpost.get());
        if (clear_exc(env)) { disconnect_guard(); return false; }
    }
    env->CallVoidMethod(conn.get(), set_conn_to, static_cast<jint>(15000));
    env->CallVoidMethod(conn.get(), set_read_to, static_cast<jint>(20000));
    env->CallVoidMethod(conn.get(), set_do_out, JNI_TRUE);
    env->CallVoidMethod(conn.get(), set_use_cache, JNI_FALSE);
    env->CallVoidMethod(conn.get(), set_redirects, JNI_FALSE);
    if (clear_exc(env)) { disconnect_guard(); return false; }

    if (!set_req_prop(env, conn.get(), set_prop, NV_OBF("Content-Type").text.c_str(), NV_OBF("application/json").text.c_str()) ||
        !set_req_prop(env, conn.get(), set_prop, NV_OBF("Accept").text.c_str(), NV_OBF("application/json").text.c_str()) ||
        !set_req_prop(env, conn.get(), set_prop, NV_OBF("User-Agent").text.c_str(), NV_OBF("Dalvik/2.1.0 (Linux; U; Android)").text.c_str()) ||
        !set_req_prop(env, conn.get(), set_prop, NV_OBF("X-Narcic-Timestamp").text.c_str(), ts_str.text.c_str()) ||
        !set_req_prop(env, conn.get(), set_prop, NV_OBF("X-Narcic-Sig").text.c_str(), sig_hex.text.c_str())) {
        disconnect_guard();
        return false;
    }

    {
        JniRef<jobject> out_stream(env, env->CallObjectMethod(conn.get(), get_out));
        if (clear_exc(env) || !out_stream) { disconnect_guard(); return false; }
        JniRef<jclass> os_cls(env, env->FindClass(NV_OBF("java/io/OutputStream").text.c_str()));
        if (clear_exc(env) || !os_cls) { disconnect_guard(); return false; }
        jmethodID os_write = env->GetMethodID(os_cls.get(), NV_OBF("write").text.c_str(), "([B)V");
        jmethodID os_close = env->GetMethodID(os_cls.get(), NV_OBF("close").text.c_str(), "()V");
        if (clear_exc(env) || !os_write || !os_close) { disconnect_guard(); return false; }

        JniRef<jbyteArray> payload(env, env->NewByteArray(2));
        if (clear_exc(env) || !payload) { disconnect_guard(); return false; }
        const jbyte empty_json[2] = {'{', '}'};
        env->SetByteArrayRegion(payload.get(), 0, 2, empty_json);
        env->CallVoidMethod(out_stream.get(), os_write, payload.get());
        env->CallVoidMethod(out_stream.get(), os_close);
        if (clear_exc(env)) { disconnect_guard(); return false; }
    }

    const jint code = env->CallIntMethod(conn.get(), get_code);
    if (clear_exc(env)) {
        disconnect_guard();
        return false;
    }
    out_http_code = static_cast<int>(code);
    if (code != 200) {
        disconnect_guard();
        return false;
    }

    JniRef<jobject> in_stream(env, env->CallObjectMethod(conn.get(), get_in));
    if (clear_exc(env) || !in_stream) {
        disconnect_guard();
        return false;
    }
    JniRef<jclass> is_cls(env, env->FindClass(NV_OBF("java/io/InputStream").text.c_str()));
    if (clear_exc(env) || !is_cls) { disconnect_guard(); return false; }
    jmethodID is_read = env->GetMethodID(is_cls.get(), NV_OBF("read").text.c_str(), "([B)I");
    jmethodID is_close = env->GetMethodID(is_cls.get(), NV_OBF("close").text.c_str(), "()V");
    if (clear_exc(env) || !is_read || !is_close) { disconnect_guard(); return false; }

    constexpr size_t kMaxResponseBytes = 8u * 1024u * 1024u;
    constexpr jsize kChunkSize = 4096;
    JniRef<jbyteArray> buf(env, env->NewByteArray(kChunkSize));
    if (clear_exc(env) || !buf) {
        env->CallVoidMethod(in_stream.get(), is_close);
        disconnect_guard();
        return false;
    }

    std::vector<jbyte> tmp_chunk(static_cast<size_t>(kChunkSize));
    bool read_ok = true;
    while (true) {
        const jint n = env->CallIntMethod(in_stream.get(), is_read, buf.get());
        if (clear_exc(env)) {
            read_ok = false;
            break;
        }
        if (n < 0) break;
        if (n == 0) continue;
        if (out_body.text.size() + static_cast<size_t>(n) > kMaxResponseBytes) {
            read_ok = false;
            break;
        }
        env->GetByteArrayRegion(buf.get(), 0, n, tmp_chunk.data());
        if (clear_exc(env)) {
            read_ok = false;
            break;
        }
        out_body.text.append(reinterpret_cast<const char*>(tmp_chunk.data()), static_cast<size_t>(n));
    }
    secure_wipe(tmp_chunk.data(), tmp_chunk.size());
    env->CallVoidMethod(in_stream.get(), is_close);
    clear_exc(env);
    disconnect_guard();

    if (!read_ok || out_body.text.empty()) {
        out_body.wipe();
        return false;
    }
    return true;
}

bool parse_https_url(
    const std::string& url,
    std::string& out_host,
    int& out_port,
    std::string& out_path
) {
    out_host.clear();
    out_port = 443;
    out_path = "/";
    if (url.size() <= 8) return false;
    if (url.compare(0, 8, "https://") != 0) return false;
    const size_t auth_start = 8u;
    size_t path_pos = url.find('/', auth_start);
    const std::string auth = (path_pos == std::string::npos)
        ? url.substr(auth_start)
        : url.substr(auth_start, path_pos - auth_start);
    if (path_pos != std::string::npos) {
        out_path = url.substr(path_pos);
        if (out_path.empty()) out_path = "/";
    }
    if (auth.empty()) return false;
    const size_t colon = auth.rfind(':');
    if (colon != std::string::npos) {
        out_host = auth.substr(0, colon);
        const std::string port_s = auth.substr(colon + 1);
        if (port_s.empty()) return false;
        long p = std::strtol(port_s.c_str(), nullptr, 10);
        if (p < 1 || p > 65535) return false;
        out_port = static_cast<int>(p);
    } else {
        out_host = auth;
    }
    return !out_host.empty() && out_host.size() <= 255u;
}

bool write_stream_bytes(
    JNIEnv* env,
    jobject os,
    jmethodID os_write,
    const uint8_t* data,
    size_t len
) {
    JniRef<jbyteArray> arr(env, env->NewByteArray(static_cast<jsize>(len)));
    if (clear_exc(env) || !arr) return false;
    env->SetByteArrayRegion(arr.get(), 0, static_cast<jsize>(len), reinterpret_cast<const jbyte*>(data));
    if (clear_exc(env)) return false;
    env->CallVoidMethod(os, os_write, arr.get());
    return !clear_exc(env);
}

bool read_stream_exact(
    JNIEnv* env,
    jobject is,
    jmethodID is_read_off,
    jbyteArray buf,
    jsize buf_cap,
    uint8_t* dst,
    size_t need
) {
    size_t got = 0;
    while (got < need) {
        const size_t rem = need - got;
        const jsize ask = static_cast<jsize>(rem < static_cast<size_t>(buf_cap) ? rem : static_cast<size_t>(buf_cap));
        const jint n = env->CallIntMethod(is, is_read_off, buf, static_cast<jint>(0), ask);
        if (clear_exc(env) || n <= 0) return false;
        env->GetByteArrayRegion(buf, 0, n, reinterpret_cast<jbyte*>(dst + got));
        if (clear_exc(env)) return false;
        got += static_cast<size_t>(n);
    }
    return true;
}

bool send_socks5_userpass(
    JNIEnv* env,
    jobject os,
    jmethodID os_write,
    jmethodID os_flush,
    jobject is,
    jmethodID is_read_off,
    jbyteArray buf,
    jsize buf_cap,
    jint socks_port
) {
    JniRef<jclass> auth_cls(env, env->FindClass(NV_OBF("java/net/Authenticator").text.c_str()));
    if (clear_exc(env) || !auth_cls) return false;
    jmethodID req_pw = env->GetStaticMethodID(
        auth_cls.get(),
        NV_OBF("requestPasswordAuthentication").text.c_str(),
        NV_OBF("(Ljava/lang/String;Ljava/net/InetAddress;ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/net/PasswordAuthentication;").text.c_str()
    );
    if (clear_exc(env) || !req_pw) return false;

    JniRef<jstring> jhost(env, env->NewStringUTF(NV_OBF("127.0.0.1").text.c_str()));
    JniRef<jstring> jproto(env, env->NewStringUTF(NV_OBF("SOCKS").text.c_str()));
    JniRef<jstring> jempty(env, env->NewStringUTF(""));
    if (clear_exc(env) || !jhost || !jproto || !jempty) return false;

    JniRef<jobject> pa(
        env,
        env->CallStaticObjectMethod(auth_cls.get(), req_pw, jhost.get(), nullptr, socks_port, jproto.get(), jempty.get(), nullptr)
    );
    if (clear_exc(env) || !pa) return false;

    JniRef<jclass> pa_cls(env, env->FindClass(NV_OBF("java/net/PasswordAuthentication").text.c_str()));
    if (clear_exc(env) || !pa_cls) return false;
    jmethodID get_user = env->GetMethodID(pa_cls.get(), NV_OBF("getUserName").text.c_str(), NV_OBF("()Ljava/lang/String;").text.c_str());
    jmethodID get_pass = env->GetMethodID(pa_cls.get(), NV_OBF("getPassword").text.c_str(), NV_OBF("()[C").text.c_str());
    if (clear_exc(env) || !get_user || !get_pass) return false;

    JniRef<jstring> juser(env, static_cast<jstring>(env->CallObjectMethod(pa.get(), get_user)));
    JniRef<jcharArray> jpass_chars(env, static_cast<jcharArray>(env->CallObjectMethod(pa.get(), get_pass)));
    if (clear_exc(env) || !juser || !jpass_chars) return false;

    JniRef<jclass> str_cls(env, env->FindClass(NV_OBF("java/lang/String").text.c_str()));
    if (clear_exc(env) || !str_cls) return false;
    jmethodID val_of = env->GetStaticMethodID(str_cls.get(), NV_OBF("valueOf").text.c_str(), NV_OBF("([C)Ljava/lang/String;").text.c_str());
    if (clear_exc(env) || !val_of) return false;
    JniRef<jstring> jpass(env, static_cast<jstring>(env->CallStaticObjectMethod(str_cls.get(), val_of, jpass_chars.get())));
    if (clear_exc(env) || !jpass) return false;

    SecureString user_s, pass_s;
    if (!read_jstring_utf(env, juser.get(), user_s) || !read_jstring_utf(env, jpass.get(), pass_s)) return false;
    if (user_s.text.empty() || user_s.text.size() > 255u || pass_s.text.empty() || pass_s.text.size() > 255u) return false;

    std::vector<uint8_t> pkt;
    pkt.reserve(3u + user_s.text.size() + pass_s.text.size());
    pkt.push_back(0x01u);
    pkt.push_back(static_cast<uint8_t>(user_s.text.size()));
    pkt.insert(pkt.end(), user_s.text.begin(), user_s.text.end());
    pkt.push_back(static_cast<uint8_t>(pass_s.text.size()));
    pkt.insert(pkt.end(), pass_s.text.begin(), pass_s.text.end());
    const bool sent = write_stream_bytes(env, os, os_write, pkt.data(), pkt.size());
    secure_wipe(pkt.data(), pkt.size());
    user_s.wipe();
    pass_s.wipe();
    if (!sent) return false;
    env->CallVoidMethod(os, os_flush);
    if (clear_exc(env)) return false;

    uint8_t auth_rep[2]{};
    if (!read_stream_exact(env, is, is_read_off, buf, buf_cap, auth_rep, 2u)) return false;
    return auth_rep[1] == 0x00u;
}

bool decode_chunked_body(const char* src, size_t len, SecureString& out, bool& out_complete) {
    out.wipe();
    out_complete = false;
    size_t pos = 0;
    while (pos < len) {
        size_t line_end = pos;
        while (line_end + 1 < len && !(src[line_end] == '\r' && src[line_end + 1] == '\n')) {
            ++line_end;
        }
        if (line_end + 1 >= len) return true;  // wait for more data
        size_t chunk_sz = 0;
        bool any_hex = false;
        for (size_t i = pos; i < line_end; ++i) {
            char c = src[i];
            if (c == ';') break;
            if (c >= '0' && c <= '9') { chunk_sz = (chunk_sz << 4) | static_cast<size_t>(c - '0'); any_hex = true; }
            else if (c >= 'a' && c <= 'f') { chunk_sz = (chunk_sz << 4) | static_cast<size_t>(c - 'a' + 10); any_hex = true; }
            else if (c >= 'A' && c <= 'F') { chunk_sz = (chunk_sz << 4) | static_cast<size_t>(c - 'A' + 10); any_hex = true; }
            else if (c == ' ' || c == '\t') continue;
            else return false;
        }
        if (!any_hex) return false;
        pos = line_end + 2;
        if (chunk_sz == 0) {
            if (pos + 2 <= len && src[pos] == '\r' && src[pos + 1] == '\n') {
                out_complete = true;
                return true;
            }
            // Also accept if EOF immediately after "0\r\n" or trailers end with "\r\n\r\n"
            for (size_t k = pos; k + 1 < len; ++k) {
                if (src[k] == '\r' && src[k + 1] == '\n') {
                    if (k == pos || (k >= pos + 2 && src[k - 2] == '\r' && src[k - 1] == '\n')) {
                        out_complete = true;
                        return true;
                    }
                }
            }
            return true;
        }
        if (pos + chunk_sz + 2 > len) return true;  // incomplete chunk
        if (out.text.size() + chunk_sz > 8u * 1024u * 1024u) return false;
        out.text.append(src + pos, chunk_sz);
        pos += chunk_sz;
        if (src[pos] != '\r' || src[pos + 1] != '\n') return false;
        pos += 2;
    }
    return true;
}

bool http_post_vault_socks5_remote_dns(
    JNIEnv* env,
    const SecureString& url_str,
    const SecureString& ts_str,
    const SecureString& sig_hex,
    jint socks_port,
    int& out_http_code,
    bool& out_tls_fail,
    SecureString& out_body
) {
    out_http_code = 0;
    out_tls_fail = false;
    out_body.wipe();
    if (socks_port < 1024 || socks_port > 65535) return false;

    std::string host;
    int target_port = 443;
    std::string path;
    if (!parse_https_url(url_str.text, host, target_port, path)) return false;

    JniRef<jclass> sock_cls(env, env->FindClass(NV_OBF("java/net/Socket").text.c_str()));
    JniRef<jclass> isa_cls(env, env->FindClass(NV_OBF("java/net/InetSocketAddress").text.c_str()));
    JniRef<jclass> os_cls(env, env->FindClass(NV_OBF("java/io/OutputStream").text.c_str()));
    JniRef<jclass> is_cls(env, env->FindClass(NV_OBF("java/io/InputStream").text.c_str()));
    if (clear_exc(env) || !sock_cls || !isa_cls || !os_cls || !is_cls) return false;

    jmethodID sock_init = env->GetMethodID(sock_cls.get(), "<init>", "()V");
    jmethodID sock_connect = env->GetMethodID(sock_cls.get(), NV_OBF("connect").text.c_str(), NV_OBF("(Ljava/net/SocketAddress;I)V").text.c_str());
    jmethodID sock_timeout = env->GetMethodID(sock_cls.get(), NV_OBF("setSoTimeout").text.c_str(), "(I)V");
    jmethodID sock_get_os = env->GetMethodID(sock_cls.get(), NV_OBF("getOutputStream").text.c_str(), NV_OBF("()Ljava/io/OutputStream;").text.c_str());
    jmethodID sock_get_is = env->GetMethodID(sock_cls.get(), NV_OBF("getInputStream").text.c_str(), NV_OBF("()Ljava/io/InputStream;").text.c_str());
    jmethodID sock_close = env->GetMethodID(sock_cls.get(), NV_OBF("close").text.c_str(), "()V");
    jmethodID isa_init = env->GetMethodID(isa_cls.get(), "<init>", NV_OBF("(Ljava/lang/String;I)V").text.c_str());
    jmethodID os_write = env->GetMethodID(os_cls.get(), NV_OBF("write").text.c_str(), "([B)V");
    jmethodID os_flush = env->GetMethodID(os_cls.get(), NV_OBF("flush").text.c_str(), "()V");
    jmethodID is_read_off = env->GetMethodID(is_cls.get(), NV_OBF("read").text.c_str(), "([BII)I");
    if (clear_exc(env) || !sock_init || !sock_connect || !sock_timeout || !sock_get_os ||
        !sock_get_is || !sock_close || !isa_init || !os_write || !os_flush || !is_read_off) {
        return false;
    }

    JniRef<jobject> raw_sock(env, env->NewObject(sock_cls.get(), sock_init));
    if (clear_exc(env) || !raw_sock) return false;
    auto close_raw = [&]() {
        clear_exc(env);
        env->CallVoidMethod(raw_sock.get(), sock_close);
        clear_exc(env);
    };

    {
        JniRef<jstring> jloop(env, env->NewStringUTF(NV_OBF("127.0.0.1").text.c_str()));
        if (clear_exc(env) || !jloop) { close_raw(); return false; }
        JniRef<jobject> isa(env, env->NewObject(isa_cls.get(), isa_init, jloop.get(), socks_port));
        if (clear_exc(env) || !isa) { close_raw(); return false; }
        env->CallVoidMethod(raw_sock.get(), sock_connect, isa.get(), static_cast<jint>(15000));
        if (clear_exc(env)) { close_raw(); return false; }
        env->CallVoidMethod(raw_sock.get(), sock_timeout, static_cast<jint>(20000));
        if (clear_exc(env)) { close_raw(); return false; }
    }

    JniRef<jobject> raw_os(env, env->CallObjectMethod(raw_sock.get(), sock_get_os));
    JniRef<jobject> raw_is(env, env->CallObjectMethod(raw_sock.get(), sock_get_is));
    if (clear_exc(env) || !raw_os || !raw_is) { close_raw(); return false; }

    constexpr jsize kChunkSize = 4096;
    JniRef<jbyteArray> buf(env, env->NewByteArray(kChunkSize));
    if (clear_exc(env) || !buf) { close_raw(); return false; }

    const uint8_t greet[4] = {0x05u, 0x02u, 0x00u, 0x02u};
    if (!write_stream_bytes(env, raw_os.get(), os_write, greet, 4u)) { close_raw(); return false; }
    env->CallVoidMethod(raw_os.get(), os_flush);
    if (clear_exc(env)) { close_raw(); return false; }

    uint8_t mrep[2]{};
    if (!read_stream_exact(env, raw_is.get(), is_read_off, buf.get(), kChunkSize, mrep, 2u) || mrep[0] != 0x05u) {
        close_raw();
        return false;
    }
    if (mrep[1] == 0x02u) {
        if (!send_socks5_userpass(env, raw_os.get(), os_write, os_flush, raw_is.get(), is_read_off, buf.get(), kChunkSize, socks_port)) {
            close_raw();
            return false;
        }
    } else if (mrep[1] != 0x00u) {
        close_raw();
        return false;
    }

    {
        std::vector<uint8_t> req;
        req.reserve(7u + host.size());
        req.push_back(0x05u);
        req.push_back(0x01u);
        req.push_back(0x00u);
        req.push_back(0x03u);
        req.push_back(static_cast<uint8_t>(host.size()));
        req.insert(req.end(), host.begin(), host.end());
        req.push_back(static_cast<uint8_t>((target_port >> 8) & 0xFF));
        req.push_back(static_cast<uint8_t>(target_port & 0xFF));
        if (!write_stream_bytes(env, raw_os.get(), os_write, req.data(), req.size())) {
            close_raw();
            return false;
        }
        env->CallVoidMethod(raw_os.get(), os_flush);
        if (clear_exc(env)) { close_raw(); return false; }
    }

    uint8_t crep[4]{};
    if (!read_stream_exact(env, raw_is.get(), is_read_off, buf.get(), kChunkSize, crep, 4u) ||
        crep[0] != 0x05u || crep[1] != 0x00u) {
        close_raw();
        return false;
    }
    uint8_t drain[260]{};
    if (crep[3] == 0x01u) {
        if (!read_stream_exact(env, raw_is.get(), is_read_off, buf.get(), kChunkSize, drain, 6u)) { close_raw(); return false; }
    } else if (crep[3] == 0x04u) {
        if (!read_stream_exact(env, raw_is.get(), is_read_off, buf.get(), kChunkSize, drain, 18u)) { close_raw(); return false; }
    } else if (crep[3] == 0x03u) {
        uint8_t dlen = 0;
        if (!read_stream_exact(env, raw_is.get(), is_read_off, buf.get(), kChunkSize, &dlen, 1u) ||
            !read_stream_exact(env, raw_is.get(), is_read_off, buf.get(), kChunkSize, drain, static_cast<size_t>(dlen) + 2u)) {
            close_raw();
            return false;
        }
    } else {
        close_raw();
        return false;
    }

    JniRef<jobject> ssl_factory(env, create_system_ssl_socket_factory(env));
    if (!ssl_factory) {
        out_tls_fail = true;
        close_raw();
        return false;
    }

    JniRef<jclass> sf_cls(env, env->FindClass(NV_OBF("javax/net/ssl/SSLSocketFactory").text.c_str()));
    JniRef<jclass> ssl_sock_cls(env, env->FindClass(NV_OBF("javax/net/ssl/SSLSocket").text.c_str()));
    JniRef<jclass> https_cls(env, env->FindClass(NV_OBF("javax/net/ssl/HttpsURLConnection").text.c_str()));
    JniRef<jclass> hv_cls(env, env->FindClass(NV_OBF("javax/net/ssl/HostnameVerifier").text.c_str()));
    if (clear_exc(env) || !sf_cls || !ssl_sock_cls || !https_cls || !hv_cls) { close_raw(); return false; }

    jmethodID sf_create = env->GetMethodID(sf_cls.get(), NV_OBF("createSocket").text.c_str(), NV_OBF("(Ljava/net/Socket;Ljava/lang/String;IZ)Ljava/net/Socket;").text.c_str());
    jmethodID ssl_hs = env->GetMethodID(ssl_sock_cls.get(), NV_OBF("startHandshake").text.c_str(), "()V");
    jmethodID ssl_sess = env->GetMethodID(ssl_sock_cls.get(), NV_OBF("getSession").text.c_str(), NV_OBF("()Ljavax/net/ssl/SSLSession;").text.c_str());
    jmethodID hv_default = env->GetStaticMethodID(https_cls.get(), NV_OBF("getDefaultHostnameVerifier").text.c_str(), NV_OBF("()Ljavax/net/ssl/HostnameVerifier;").text.c_str());
    jmethodID hv_verify = env->GetMethodID(hv_cls.get(), NV_OBF("verify").text.c_str(), NV_OBF("(Ljava/lang/String;Ljavax/net/ssl/SSLSession;)Z").text.c_str());
    if (clear_exc(env) || !sf_create || !ssl_hs || !ssl_sess || !hv_default || !hv_verify) { close_raw(); return false; }

    JniRef<jstring> jtarget_host(env, env->NewStringUTF(host.c_str()));
    if (clear_exc(env) || !jtarget_host) { close_raw(); return false; }
    JniRef<jobject> ssl_sock(env, env->CallObjectMethod(ssl_factory.get(), sf_create, raw_sock.get(), jtarget_host.get(), static_cast<jint>(target_port), JNI_TRUE));
    if (clear_exc(env) || !ssl_sock || !env->IsInstanceOf(ssl_sock.get(), ssl_sock_cls.get())) {
        out_tls_fail = true;
        close_raw();
        return false;
    }

    auto close_ssl = [&]() {
        clear_exc(env);
        env->CallVoidMethod(ssl_sock.get(), sock_close);
        clear_exc(env);
    };

    env->CallVoidMethod(ssl_sock.get(), ssl_hs);
    if (clear_exc(env)) { out_tls_fail = true; close_ssl(); return false; }

    JniRef<jobject> hv(env, env->CallStaticObjectMethod(https_cls.get(), hv_default));
    JniRef<jobject> sess(env, env->CallObjectMethod(ssl_sock.get(), ssl_sess));
    if (clear_exc(env) || !hv || !sess) { out_tls_fail = true; close_ssl(); return false; }
    if (env->CallBooleanMethod(hv.get(), hv_verify, jtarget_host.get(), sess.get()) != JNI_TRUE || clear_exc(env)) {
        out_tls_fail = true;
        close_ssl();
        return false;
    }

    JniRef<jobject> ssl_os(env, env->CallObjectMethod(ssl_sock.get(), sock_get_os));
    JniRef<jobject> ssl_is(env, env->CallObjectMethod(ssl_sock.get(), sock_get_is));
    if (clear_exc(env) || !ssl_os || !ssl_is) { close_ssl(); return false; }

    {
        SecureString req_http;
        req_http.text.reserve(256u + path.size() + host.size());
        req_http.text += "POST ";
        req_http.text += path;
        req_http.text += " HTTP/1.1\r\nHost: ";
        req_http.text += host;
        if (target_port != 443) {
            char pbuf[16]{};
            std::snprintf(pbuf, sizeof(pbuf), ":%d", target_port);
            req_http.text += pbuf;
        }
        req_http.text += "\r\nContent-Type: application/json\r\nAccept: application/json\r\nAccept-Encoding: identity\r\nUser-Agent: Dalvik/2.1.0 (Linux; U; Android)\r\nX-Narcic-Timestamp: ";
        req_http.text += ts_str.text;
        req_http.text += "\r\nX-Narcic-Sig: ";
        req_http.text += sig_hex.text;
        req_http.text += "\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}";
        const bool sent = write_stream_bytes(env, ssl_os.get(), os_write, reinterpret_cast<const uint8_t*>(req_http.text.data()), req_http.text.size());
        req_http.wipe();
        if (!sent) { close_ssl(); return false; }
        env->CallVoidMethod(ssl_os.get(), os_flush);
        if (clear_exc(env)) { close_ssl(); return false; }
    }

    constexpr size_t kMaxHttpBytes = 8u * 1024u * 1024u + 65536u;
    std::string raw_http;
    std::vector<jbyte> tmp_chunk(static_cast<size_t>(kChunkSize));
    bool headers_parsed = false;
    size_t body_offset = 0;
    long content_length = -1;
    bool is_chunked = false;
    bool chunk_done = false;

    while (true) {
        const jint n = env->CallIntMethod(ssl_is.get(), is_read_off, buf.get(), static_cast<jint>(0), kChunkSize);
        if (clear_exc(env)) {
            raw_http.clear();
            break;
        }
        if (n < 0) break;
        if (n == 0) continue;
        if (raw_http.size() + static_cast<size_t>(n) > kMaxHttpBytes) {
            raw_http.clear();
            break;
        }
        env->GetByteArrayRegion(buf.get(), 0, n, tmp_chunk.data());
        if (clear_exc(env)) {
            raw_http.clear();
            break;
        }
        raw_http.append(reinterpret_cast<const char*>(tmp_chunk.data()), static_cast<size_t>(n));

        if (!headers_parsed) {
            const size_t sep = raw_http.find("\r\n\r\n");
            if (sep == std::string::npos) {
                if (raw_http.size() > 65536u) { raw_http.clear(); break; }
                continue;
            }
            headers_parsed = true;
            body_offset = sep + 4u;

            const size_t sp = raw_http.find(' ');
            if (sp != std::string::npos && sp + 4 <= sep) {
                out_http_code = static_cast<int>(std::strtol(raw_http.c_str() + sp + 1, nullptr, 10));
            }
            if (out_http_code != 200) {
                break;
            }
            std::string lower_hdrs = raw_http.substr(0, sep);
            for (size_t i = 0; i < lower_hdrs.size(); ++i) {
                lower_hdrs[i] = static_cast<char>(std::tolower(static_cast<unsigned char>(lower_hdrs[i])));
            }
            if (lower_hdrs.find("transfer-encoding:") != std::string::npos &&
                lower_hdrs.find("chunked") != std::string::npos) {
                is_chunked = true;
            }
            const size_t cl_pos = lower_hdrs.find("\r\ncontent-length:");
            if (!is_chunked && cl_pos != std::string::npos) {
                const char* p = lower_hdrs.c_str() + cl_pos + 17;
                while (*p == ' ' || *p == '\t') ++p;
                content_length = std::strtol(p, nullptr, 10);
            }
        }

        if (headers_parsed) {
            const size_t body_len = raw_http.size() - body_offset;
            if (!is_chunked && content_length >= 0 && body_len >= static_cast<size_t>(content_length)) {
                break;
            }
            if (is_chunked) {
                SecureString tmp_dec;
                bool ok = decode_chunked_body(raw_http.data() + body_offset, body_len, tmp_dec, chunk_done);
                if (!ok) { raw_http.clear(); break; }
                if (chunk_done) {
                    out_body = std::move(tmp_dec);
                    break;
                }
            }
        }
    }
    secure_wipe(tmp_chunk.data(), tmp_chunk.size());
    close_ssl();

    if (!headers_parsed || out_http_code != 200) {
        out_body.wipe();
        if (!raw_http.empty()) secure_wipe(&raw_http[0], raw_http.size());
        return false;
    }

    if (is_chunked) {
        if (!chunk_done) {
            SecureString tmp_dec;
            bool ok = decode_chunked_body(raw_http.data() + body_offset, raw_http.size() - body_offset, tmp_dec, chunk_done);
            if (ok && !tmp_dec.text.empty()) out_body = std::move(tmp_dec);
        }
    } else if (body_offset < raw_http.size()) {
        size_t take = raw_http.size() - body_offset;
        if (content_length >= 0 && static_cast<size_t>(content_length) < take) {
            take = static_cast<size_t>(content_length);
        }
        out_body.text.assign(raw_http.data() + body_offset, take);
    }
    if (!raw_http.empty()) secure_wipe(&raw_http[0], raw_http.size());

    if (out_body.text.empty()) {
        out_body.wipe();
        return false;
    }
    return true;
}

jobject create_loopback_socks_proxy(JNIEnv* env, jclass proxy_cls, jint socks_port) {
    if (socks_port < 1024 || socks_port > 65535) return nullptr;

    JniRef<jclass> isa_cls(env, env->FindClass(NV_OBF("java/net/InetSocketAddress").text.c_str()));
    if (clear_exc(env) || !isa_cls) return nullptr;
    jmethodID isa_init = env->GetMethodID(isa_cls.get(), "<init>", NV_OBF("(Ljava/lang/String;I)V").text.c_str());
    if (clear_exc(env) || !isa_init) return nullptr;

    JniRef<jstring> jhost(env, env->NewStringUTF(NV_OBF("127.0.0.1").text.c_str()));
    if (clear_exc(env) || !jhost) return nullptr;
    JniRef<jobject> sa(env, env->NewObject(isa_cls.get(), isa_init, jhost.get(), socks_port));
    if (clear_exc(env) || !sa) return nullptr;

    JniRef<jclass> pt_cls(env, env->FindClass(NV_OBF("java/net/Proxy$Type").text.c_str()));
    if (clear_exc(env) || !pt_cls) return nullptr;
    jfieldID socks_fld = env->GetStaticFieldID(
        pt_cls.get(),
        NV_OBF("SOCKS").text.c_str(),
        NV_OBF("Ljava/net/Proxy$Type;").text.c_str()
    );
    if (clear_exc(env) || !socks_fld) return nullptr;
    JniRef<jobject> socks_type(env, env->GetStaticObjectField(pt_cls.get(), socks_fld));
    if (clear_exc(env) || !socks_type) return nullptr;

    jmethodID proxy_init = env->GetMethodID(
        proxy_cls,
        "<init>",
        NV_OBF("(Ljava/net/Proxy$Type;Ljava/net/SocketAddress;)V").text.c_str()
    );
    if (clear_exc(env) || !proxy_init) return nullptr;
    jobject res = env->NewObject(proxy_cls, proxy_init, socks_type.get(), sa.get());
    if (clear_exc(env)) return nullptr;
    return res;
}

bool http_post_vault(
    JNIEnv* env,
    const SecureString& url_str,
    const SecureString& ts_str,
    const SecureString& sig_hex,
    jint socks_port,
    int& out_http_code,
    bool& out_tls_fail,
    SecureString& out_body
) {
    out_http_code = 0;
    out_tls_fail = false;
    out_body.wipe();

    if (socks_port >= 1024 && socks_port <= 65535) {
        bool sock_tls = false;
        if (http_post_vault_socks5_remote_dns(env, url_str, ts_str, sig_hex, socks_port, out_http_code, sock_tls, out_body)) {
            return true;
        }
        if (sock_tls) out_tls_fail = true;
        if (out_http_code > 0 && out_http_code != 200) {
            return false;
        }
        out_http_code = 0;
    }

    JniRef<jclass> url_cls(env, env->FindClass(NV_OBF("java/net/URL").text.c_str()));
    if (clear_exc(env) || !url_cls) return false;
    jmethodID url_init = env->GetMethodID(url_cls.get(), "<init>", NV_OBF("(Ljava/lang/String;)V").text.c_str());
    jmethodID open_conn_proxy = env->GetMethodID(
        url_cls.get(),
        NV_OBF("openConnection").text.c_str(),
        NV_OBF("(Ljava/net/Proxy;)Ljava/net/URLConnection;").text.c_str()
    );
    if (clear_exc(env) || url_init == nullptr || open_conn_proxy == nullptr) return false;

    JniRef<jclass> proxy_cls(env, env->FindClass(NV_OBF("java/net/Proxy").text.c_str()));
    if (clear_exc(env) || !proxy_cls) return false;
    jfieldID no_proxy_fld = env->GetStaticFieldID(
        proxy_cls.get(),
        NV_OBF("NO_PROXY").text.c_str(),
        NV_OBF("Ljava/net/Proxy;").text.c_str()
    );
    if (clear_exc(env) || no_proxy_fld == nullptr) return false;
    JniRef<jobject> no_proxy(env, env->GetStaticObjectField(proxy_cls.get(), no_proxy_fld));
    if (clear_exc(env) || !no_proxy) return false;

    JniRef<jobject> url_obj(env, nullptr);
    {
        JniRef<jstring> jurl(env, env->NewStringUTF(url_str.text.c_str()));
        if (clear_exc(env) || !jurl) return false;
        url_obj.ref = env->NewObject(url_cls.get(), url_init, jurl.get());
        if (clear_exc(env) || !url_obj) return false;
    }

    bool proxy_tls = false;
    if (http_post_vault_with_proxy(env, url_obj.get(), open_conn_proxy, no_proxy.get(), ts_str, sig_hex, out_http_code, proxy_tls, out_body)) {
        return true;
    }
    if (proxy_tls) out_tls_fail = true;
    if (out_http_code > 0 && out_http_code != 200) {
        return false;
    }
    out_http_code = 0;

    if (socks_port >= 1024 && socks_port <= 65535) {
        JniRef<jobject> socks_proxy(env, create_loopback_socks_proxy(env, proxy_cls.get(), socks_port));
        bool fb_tls = false;
        if (socks_proxy &&
            http_post_vault_with_proxy(env, url_obj.get(), open_conn_proxy, socks_proxy.get(), ts_str, sig_hex, out_http_code, fb_tls, out_body)) {
            return true;
        }
        if (fb_tls) out_tls_fail = true;
    }
    return false;
}

jstring make_vault_err(JNIEnv* env, const char* code) {
    std::string msg = "!ERR:";
    msg += (code != nullptr && *code != '\0') ? code : "UNKNOWN";
    return env->NewStringUTF(msg.c_str());
}

jstring JNICALL native_fetch_vault(JNIEnv* env, jclass /*clazz*/, jobject context, jstring jsecret, jint socks_port) {
#if !VAULT_CFG_ENABLED
    (void)context;
    (void)jsecret;
    (void)socks_port;
    return make_vault_err(env, "DISABLED");
#else
    SecureString secret;
    if (!read_jstring_utf(env, jsecret, secret)) {
        return make_vault_err(env, "EMPTY");
    }
    while (!secret.text.empty() &&
           (secret.text.back() == ' ' || secret.text.back() == '\t' ||
            secret.text.back() == '\r' || secret.text.back() == '\n')) {
        secret.text.pop_back();
    }
    size_t lead = 0;
    while (lead < secret.text.size() &&
           (secret.text[lead] == ' ' || secret.text[lead] == '\t' ||
            secret.text[lead] == '\r' || secret.text[lead] == '\n')) {
        ++lead;
    }
    if (lead > 0) {
        secret.text.erase(0, lead);
    }
    if (secret.text.empty()) {
        secret.wipe();
        return make_vault_err(env, "EMPTY");
    }

    uint8_t master_key[32]{};
    const char* verify_reason = "SEC";
    if (!verify_apk_identity(env, context, master_key, verify_reason)) {
        secret.wipe();
        secure_wipe(master_key, sizeof(master_key));
        return make_vault_err(env, verify_reason);
    }

    struct timespec now_ts{};
    if (clock_gettime(CLOCK_REALTIME, &now_ts) != 0) {
        secret.wipe();
        secure_wipe(master_key, sizeof(master_key));
        return make_vault_err(env, "CLK");
    }
    const long long ms = static_cast<long long>(now_ts.tv_sec) * 1000LL +
                         static_cast<long long>(now_ts.tv_nsec / 1000000LL);
    SecureString ts_str;
    char ts_buf[32]{};
    std::snprintf(ts_buf, sizeof(ts_buf), "%lld", ms);
    ts_str.text.assign(ts_buf);
    secure_wipe(ts_buf, sizeof(ts_buf));

    SecureBytes aes_key(32);
    SecureString sig_hex;
    {
        Sha256::hash(
            reinterpret_cast<const uint8_t*>(secret.text.data()),
            secret.text.size(),
            aes_key.data.data()
        );
        sig_hex = hmac_sha256_hex(
            reinterpret_cast<const uint8_t*>(secret.text.data()),
            secret.text.size(),
            reinterpret_cast<const uint8_t*>(ts_str.text.data()),
            ts_str.text.size()
        );
        secret.wipe();
    }

    SecureString raw_response;
    bool fetched = false;
    bool url_missing = false;
    int http_code = 0;
    bool tls_fail = false;
    {
        SecureString url_str = decode_bound_string(
            VAULT_URL_SHARE_A,
            VAULT_URL_SHARE_B,
            VAULT_URL_SHARE_C,
            master_key,
            VAULT_URL_SALT,
            VAULT_URL_MUL
        );
        secure_wipe(master_key, sizeof(master_key));
        if (url_str.text.empty()) {
            url_missing = true;
        } else {
            fetched = http_post_vault(env, url_str, ts_str, sig_hex, socks_port, http_code, tls_fail, raw_response);
        }
    }
    sig_hex.wipe();
    ts_str.wipe();

    if (url_missing) {
        return make_vault_err(env, "URL");
    }
    if (!fetched) {
        if (http_code == 200) {
            return make_vault_err(env, "ENV");
        }
        if (http_code > 0) {
            char hbuf[24]{};
            std::snprintf(hbuf, sizeof(hbuf), "HTTP_%d", http_code);
            return make_vault_err(env, hbuf);
        }
        return make_vault_err(env, tls_fail ? "TLS" : "NET");
    }

    int ver = -1;
    std::string iv_b64;
    std::string d_b64;
    const bool parsed = parse_vault_envelope(
        raw_response.text.data(),
        raw_response.text.size(),
        ver,
        iv_b64,
        d_b64
    );
    raw_response.wipe();
    if (!parsed || ver != 1) {
        return make_vault_err(env, "ENV");
    }

    SecureBytes iv_bytes;
    SecureBytes ct_bytes;
    if (!base64_decode(iv_b64.data(), iv_b64.size(), iv_bytes) || iv_bytes.data.size() != 12u) {
        return make_vault_err(env, "DEC");
    }
    if (!base64_decode(d_b64.data(), d_b64.size(), ct_bytes) || ct_bytes.data.size() < 16u) {
        return make_vault_err(env, "DEC");
    }

    SecureString plaintext;
    const bool dec_ok = aes256_gcm_decrypt(
        aes_key.data.data(),
        iv_bytes.data.data(),
        ct_bytes.data.data(),
        ct_bytes.data.size(),
        plaintext
    );
    aes_key.wipe();
    iv_bytes.wipe();
    ct_bytes.wipe();

    if (!dec_ok || plaintext.text.empty()) {
        return make_vault_err(env, "DEC");
    }

    jstring result = env->NewStringUTF(plaintext.text.c_str());
    plaintext.wipe();
    if (clear_exc(env) || result == nullptr) {
        return make_vault_err(env, "JNI");
    }
    return result;
#endif
}

}  // namespace

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* /*reserved*/) {
    if (vm == nullptr) return JNI_ERR;
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK || env == nullptr) {
        return JNI_ERR;
    }

    using namespace narcic_vault;
    SecureString cls_name = NV_OBF("dev/valid7996/narcicgeteway/vault/NarcicVaultBridge");
    jclass bridge_cls = env->FindClass(cls_name.text.c_str());
    cls_name.wipe();
    if (env->ExceptionCheck() || bridge_cls == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return JNI_ERR;
    }

    SecureString m_name = NV_OBF("a");
    SecureString m_sig = NV_OBF("(Landroid/content/Context;Ljava/lang/String;I)Ljava/lang/String;");
    const JNINativeMethod method = {
        const_cast<char*>(m_name.text.c_str()),
        const_cast<char*>(m_sig.text.c_str()),
        reinterpret_cast<void*>(&native_fetch_vault),
    };
    const jint rc = env->RegisterNatives(bridge_cls, &method, 1);
    m_name.wipe();
    m_sig.wipe();
    env->DeleteLocalRef(bridge_cls);
    if (env->ExceptionCheck() || rc != JNI_OK) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return JNI_ERR;
    }
    return JNI_VERSION_1_6;
}
