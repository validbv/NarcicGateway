#include <jni.h>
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
#if VAULT_CFG_ENABLED && (VAULT_ALLOWED_CERT_COUNT > 0)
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
        if (clear_exc(env) || !sig_obj) return false;
        JniRef<jbyteArray> raw_arr(
            env,
            static_cast<jbyteArray>(env->CallObjectMethod(sig_obj.get(), to_byte_arr))
        );
        if (clear_exc(env) || !raw_arr) return false;

        const jsize len = env->GetArrayLength(raw_arr.get());
        if (clear_exc(env) || len <= 0) return false;
        jbyte* ptr = env->GetByteArrayElements(raw_arr.get(), nullptr);
        if (clear_exc(env) || ptr == nullptr) return false;

        uint8_t digest[32]{};
        Sha256::hash(reinterpret_cast<const uint8_t*>(ptr), static_cast<size_t>(len), digest);
        env->ReleaseByteArrayElements(raw_arr.get(), ptr, JNI_ABORT);

        uint8_t candidate_key[32]{};
        const bool ok = unwrap_master_key_for_cert(digest, pkg_digest, candidate_key);
        secure_wipe(digest, sizeof(digest));
        if (!ok) {
            secure_wipe(candidate_key, sizeof(candidate_key));
            secure_wipe(out_master_key, 32u);
            return false;
        }
        if (i == 0) {
            std::memcpy(out_master_key, candidate_key, 32u);
        }
        secure_wipe(candidate_key, sizeof(candidate_key));
    }
    return true;
}

bool verify_apk_identity(JNIEnv* env, jobject context, uint8_t out_master_key[32]) {
#if !VAULT_CFG_ENABLED
    (void)env;
    (void)context;
    secure_wipe(out_master_key, 32u);
    return false;
#else
    if (context == nullptr) return false;
    if (has_ptrace_tracer() || has_hook_framework() || is_debuggable_app(env, context)) {
        return false;
    }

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
                        jmethodID get_apk_signers = env->GetMethodID(
                            si_cls.get(),
                            NV_OBF("getApkContentsSigners").text.c_str(),
                            NV_OBF("()[Landroid/content/pm/Signature;").text.c_str()
                        );
                        if (!clear_exc(env) && get_apk_signers != nullptr) {
                            JniRef<jobjectArray> signers(
                                env,
                                static_cast<jobjectArray>(env->CallObjectMethod(signing_info.get(), get_apk_signers))
                            );
                            if (!clear_exc(env) && signers) {
                                verified = check_signature_array(env, signers.get(), pkg_digest, out_master_key);
                            }
                        }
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
        secure_wipe(out_master_key, 32u);
    }
    return verified;
#endif
}

bool apply_system_only_tls(JNIEnv* env, jobject https_conn) {
    JniRef<jclass> ks_cls(env, env->FindClass(NV_OBF("java/security/KeyStore").text.c_str()));
    if (clear_exc(env) || !ks_cls) return false;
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
        return false;
    }

    JniRef<jstring> jandroid_store(env, env->NewStringUTF(NV_OBF("AndroidCAStore").text.c_str()));
    if (clear_exc(env) || !jandroid_store) return false;
    JniRef<jobject> sys_ks(env, env->CallStaticObjectMethod(ks_cls.get(), ks_get_inst, jandroid_store.get()));
    if (clear_exc(env) || !sys_ks) return false;
    env->CallVoidMethod(sys_ks.get(), ks_load, nullptr, nullptr);
    if (clear_exc(env)) return false;

    JniRef<jstring> jdef_type(env, static_cast<jstring>(env->CallStaticObjectMethod(ks_cls.get(), ks_get_def)));
    if (clear_exc(env) || !jdef_type) return false;
    JniRef<jobject> filtered_ks(env, env->CallStaticObjectMethod(ks_cls.get(), ks_get_inst, jdef_type.get()));
    if (clear_exc(env) || !filtered_ks) return false;
    env->CallVoidMethod(filtered_ks.get(), ks_load, nullptr, nullptr);
    if (clear_exc(env)) return false;

    JniRef<jobject> aliases_enum(env, env->CallObjectMethod(sys_ks.get(), ks_aliases));
    if (clear_exc(env) || !aliases_enum) return false;

    JniRef<jclass> enum_cls(env, env->FindClass(NV_OBF("java/util/Enumeration").text.c_str()));
    if (clear_exc(env) || !enum_cls) return false;
    jmethodID enum_has_more = env->GetMethodID(enum_cls.get(), NV_OBF("hasMoreElements").text.c_str(), "()Z");
    jmethodID enum_next = env->GetMethodID(enum_cls.get(), NV_OBF("nextElement").text.c_str(), NV_OBF("()Ljava/lang/Object;").text.c_str());
    if (clear_exc(env) || !enum_has_more || !enum_next) return false;

    const SecureString user_prefix = NV_OBF("user:");
    size_t copied_certs = 0;
    while (env->CallBooleanMethod(aliases_enum.get(), enum_has_more) == JNI_TRUE) {
        if (clear_exc(env)) return false;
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
    if (clear_exc(env) || copied_certs == 0) return false;

    JniRef<jclass> tmf_cls(env, env->FindClass(NV_OBF("javax/net/ssl/TrustManagerFactory").text.c_str()));
    if (clear_exc(env) || !tmf_cls) return false;
    jmethodID tmf_get_def = env->GetStaticMethodID(tmf_cls.get(), NV_OBF("getDefaultAlgorithm").text.c_str(), NV_OBF("()Ljava/lang/String;").text.c_str());
    jmethodID tmf_get_inst = env->GetStaticMethodID(tmf_cls.get(), NV_OBF("getInstance").text.c_str(), NV_OBF("(Ljava/lang/String;)Ljavax/net/ssl/TrustManagerFactory;").text.c_str());
    jmethodID tmf_init = env->GetMethodID(tmf_cls.get(), NV_OBF("init").text.c_str(), NV_OBF("(Ljava/security/KeyStore;)V").text.c_str());
    jmethodID tmf_get_tms = env->GetMethodID(tmf_cls.get(), NV_OBF("getTrustManagers").text.c_str(), NV_OBF("()[Ljavax/net/ssl/TrustManager;").text.c_str());
    if (clear_exc(env) || !tmf_get_def || !tmf_get_inst || !tmf_init || !tmf_get_tms) return false;

    JniRef<jstring> jalg(env, static_cast<jstring>(env->CallStaticObjectMethod(tmf_cls.get(), tmf_get_def)));
    if (clear_exc(env) || !jalg) return false;
    JniRef<jobject> tmf(env, env->CallStaticObjectMethod(tmf_cls.get(), tmf_get_inst, jalg.get()));
    if (clear_exc(env) || !tmf) return false;
    env->CallVoidMethod(tmf.get(), tmf_init, filtered_ks.get());
    if (clear_exc(env)) return false;
    JniRef<jobjectArray> tms(env, static_cast<jobjectArray>(env->CallObjectMethod(tmf.get(), tmf_get_tms)));
    if (clear_exc(env) || !tms) return false;

    JniRef<jclass> ssl_cls(env, env->FindClass(NV_OBF("javax/net/ssl/SSLContext").text.c_str()));
    if (clear_exc(env) || !ssl_cls) return false;
    jmethodID ssl_get_inst = env->GetStaticMethodID(ssl_cls.get(), NV_OBF("getInstance").text.c_str(), NV_OBF("(Ljava/lang/String;)Ljavax/net/ssl/SSLContext;").text.c_str());
    jmethodID ssl_init = env->GetMethodID(ssl_cls.get(), NV_OBF("init").text.c_str(), NV_OBF("([Ljavax/net/ssl/KeyManager;[Ljavax/net/ssl/TrustManager;Ljava/security/SecureRandom;)V").text.c_str());
    jmethodID ssl_get_sf = env->GetMethodID(ssl_cls.get(), NV_OBF("getSocketFactory").text.c_str(), NV_OBF("()Ljavax/net/ssl/SSLSocketFactory;").text.c_str());
    if (clear_exc(env) || !ssl_get_inst || !ssl_init || !ssl_get_sf) return false;

    JniRef<jstring> jtls(env, env->NewStringUTF(NV_OBF("TLS").text.c_str()));
    if (clear_exc(env) || !jtls) return false;
    JniRef<jobject> ssl_ctx(env, env->CallStaticObjectMethod(ssl_cls.get(), ssl_get_inst, jtls.get()));
    if (clear_exc(env) || !ssl_ctx) return false;
    env->CallVoidMethod(ssl_ctx.get(), ssl_init, nullptr, tms.get(), nullptr);
    if (clear_exc(env)) return false;
    JniRef<jobject> sock_factory(env, env->CallObjectMethod(ssl_ctx.get(), ssl_get_sf));
    if (clear_exc(env) || !sock_factory) return false;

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
    SecureString& out_body
) {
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
    if (clear_exc(env) || code != 200) {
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
    SecureString& out_body
) {
    out_body.wipe();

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

    if (http_post_vault_with_proxy(env, url_obj.get(), open_conn_proxy, no_proxy.get(), ts_str, sig_hex, out_body)) {
        return true;
    }

    if (socks_port >= 1024 && socks_port <= 65535) {
        JniRef<jobject> socks_proxy(env, create_loopback_socks_proxy(env, proxy_cls.get(), socks_port));
        if (socks_proxy &&
            http_post_vault_with_proxy(env, url_obj.get(), open_conn_proxy, socks_proxy.get(), ts_str, sig_hex, out_body)) {
            return true;
        }
    }
    return false;
}

jstring JNICALL native_fetch_vault(JNIEnv* env, jclass /*clazz*/, jobject context, jstring jsecret, jint socks_port) {
#if !VAULT_CFG_ENABLED
    (void)context;
    (void)jsecret;
    (void)socks_port;
    return env->NewStringUTF("");
#else
    SecureString secret;
    if (!read_jstring_utf(env, jsecret, secret)) {
        return env->NewStringUTF("");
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
        return env->NewStringUTF("");
    }

    uint8_t master_key[32]{};
    if (!verify_apk_identity(env, context, master_key)) {
        secret.wipe();
        secure_wipe(master_key, sizeof(master_key));
        return env->NewStringUTF("");
    }

    struct timespec now_ts{};
    if (clock_gettime(CLOCK_REALTIME, &now_ts) != 0) {
        secret.wipe();
        secure_wipe(master_key, sizeof(master_key));
        return env->NewStringUTF("");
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
        if (!url_str.text.empty()) {
            fetched = http_post_vault(env, url_str, ts_str, sig_hex, socks_port, raw_response);
        }
    }
    sig_hex.wipe();
    ts_str.wipe();

    if (!fetched) {
        return env->NewStringUTF("");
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
        return env->NewStringUTF("");
    }

    SecureBytes iv_bytes;
    SecureBytes ct_bytes;
    if (!base64_decode(iv_b64.data(), iv_b64.size(), iv_bytes) || iv_bytes.data.size() != 12u) {
        return env->NewStringUTF("");
    }
    if (!base64_decode(d_b64.data(), d_b64.size(), ct_bytes) || ct_bytes.data.size() < 16u) {
        return env->NewStringUTF("");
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
        return env->NewStringUTF("");
    }

    jstring result = env->NewStringUTF(plaintext.text.c_str());
    plaintext.wipe();
    if (clear_exc(env) || result == nullptr) {
        return env->NewStringUTF("");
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
