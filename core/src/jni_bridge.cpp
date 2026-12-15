#include <jni.h>
#include <string>
#include <vector>
#include "telefam_core.hpp"

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeConstantTimeEquals(
    JNIEnv* env,
    jobject /* thiz */,
    jstring lhs,
    jstring rhs) {
    const char* lhs_chars = env->GetStringUTFChars(lhs, nullptr);
    const char* rhs_chars = env->GetStringUTFChars(rhs, nullptr);
    std::string lhs_str = lhs_chars ? lhs_chars : "";
    std::string rhs_str = rhs_chars ? rhs_chars : "";
    if (lhs_chars) env->ReleaseStringUTFChars(lhs, lhs_chars);
    if (rhs_chars) env->ReleaseStringUTFChars(rhs, rhs_chars);
    return telefam::core::constant_time_equals(lhs_str, rhs_str) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeNormalizePhone(
    JNIEnv* env,
    jobject /* thiz */,
    jstring iso_code,
    jstring raw_input) {
    const char* iso_chars = env->GetStringUTFChars(iso_code, nullptr);
    const char* raw_chars = env->GetStringUTFChars(raw_input, nullptr);
    std::string iso_str = iso_chars ? iso_chars : "";
    std::string raw_str = raw_chars ? raw_chars : "";
    if (iso_chars) env->ReleaseStringUTFChars(iso_code, iso_chars);
    if (raw_chars) env->ReleaseStringUTFChars(raw_input, raw_chars);

    auto result = telefam::core::validate_and_normalize_phone(iso_str, raw_str);
    std::string output = result.is_valid ? result.normalized_e164 : "";
    return env->NewStringUTF(output.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeBuildPopPayload(
    JNIEnv* env,
    jobject /* thiz */,
    jstring method,
    jstring path,
    jlong timestamp_sec,
    jstring nonce,
    jstring body_sha256) {
    const char* m = env->GetStringUTFChars(method, nullptr);
    const char* p = env->GetStringUTFChars(path, nullptr);
    const char* n = env->GetStringUTFChars(nonce, nullptr);
    const char* b = env->GetStringUTFChars(body_sha256, nullptr);

    std::string payload = telefam::core::build_canonical_pop_payload(
        m ? m : "", p ? p : "", static_cast<int64_t>(timestamp_sec), n ? n : "", b ? b : "");

    if (m) env->ReleaseStringUTFChars(method, m);
    if (p) env->ReleaseStringUTFChars(path, p);
    if (n) env->ReleaseStringUTFChars(nonce, n);
    if (b) env->ReleaseStringUTFChars(body_sha256, b);

    return env->NewStringUTF(payload.c_str());
}

JNIEXPORT jint JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeInspectImageMagicBytes(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray header_bytes) {
    if (header_bytes == nullptr) return 0;
    jsize len = env->GetArrayLength(header_bytes);
    if (len <= 0) return 0;
    jbyte* raw = env->GetByteArrayElements(header_bytes, nullptr);
    auto kind = telefam::core::inspect_image_magic_bytes(
        reinterpret_cast<const uint8_t*>(raw), static_cast<std::size_t>(len));
    env->ReleaseByteArrayElements(header_bytes, raw, JNI_ABORT);
    return static_cast<jint>(kind);
}

JNIEXPORT jstring JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeSanitizeUsername(
    JNIEnv* env,
    jobject /* thiz */,
    jstring raw_username) {
    const char* raw = raw_username ? env->GetStringUTFChars(raw_username, nullptr) : nullptr;
    auto res = telefam::core::sanitize_username(raw ? raw : "");
    if (raw) env->ReleaseStringUTFChars(raw_username, raw);
    std::string out = res.is_valid ? res.sanitized : "";
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeSanitizeProfileText(
    JNIEnv* env,
    jobject /* thiz */,
    jstring raw_text,
    jint max_len,
    jboolean allow_empty) {
    const char* raw = raw_text ? env->GetStringUTFChars(raw_text, nullptr) : nullptr;
    auto res = telefam::core::sanitize_profile_text(
        raw ? raw : "", static_cast<std::size_t>(max_len > 0 ? max_len : 1), allow_empty == JNI_TRUE);
    if (raw) env->ReleaseStringUTFChars(raw_text, raw);
    std::string out = res.is_valid ? res.sanitized : "";
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeValidateDobMinAge13(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jint year,
    jint month,
    jint day,
    jint cur_year,
    jint cur_month,
    jint cur_day) {
    return telefam::core::validate_dob_min_age_13(year, month, day, cur_year, cur_month, cur_day)
        ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeComputeSafetyNumber60(
    JNIEnv* env,
    jobject /* thiz */,
    jstring local_user_id,
    jstring local_identity_b64,
    jstring remote_user_id,
    jstring remote_identity_b64) {
    const char* lu = local_user_id ? env->GetStringUTFChars(local_user_id, nullptr) : nullptr;
    const char* li = local_identity_b64 ? env->GetStringUTFChars(local_identity_b64, nullptr) : nullptr;
    const char* ru = remote_user_id ? env->GetStringUTFChars(remote_user_id, nullptr) : nullptr;
    const char* ri = remote_identity_b64 ? env->GetStringUTFChars(remote_identity_b64, nullptr) : nullptr;

    std::string out = telefam::core::compute_safety_number_60(
        lu ? lu : "",
        li ? li : "",
        ru ? ru : "",
        ri ? ri : "");

    if (lu) env->ReleaseStringUTFChars(local_user_id, lu);
    if (li) env->ReleaseStringUTFChars(local_identity_b64, li);
    if (ru) env->ReleaseStringUTFChars(remote_user_id, ru);
    if (ri) env->ReleaseStringUTFChars(remote_identity_b64, ri);

    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeSanitizeChatMessage(
    JNIEnv* env,
    jobject /* thiz */,
    jstring raw_text,
    jint max_len) {
    const char* raw = raw_text ? env->GetStringUTFChars(raw_text, nullptr) : nullptr;
    auto res = telefam::core::sanitize_chat_message(
        raw ? raw : "",
        static_cast<std::size_t>(max_len > 0 ? max_len : 4096));
    if (raw) env->ReleaseStringUTFChars(raw_text, raw);
    std::string out = res.is_valid ? res.sanitized : "";
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jintArray JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeQuantizeWaveform(
    JNIEnv* env,
    jobject /* thiz */,
    jintArray samples,
    jint bucket_count) {
    std::vector<int> input;
    if (samples != nullptr) {
        jsize len = env->GetArrayLength(samples);
        if (len > 0) {
            jint* raw = env->GetIntArrayElements(samples, nullptr);
            input.assign(raw, raw + len);
            env->ReleaseIntArrayElements(samples, raw, JNI_ABORT);
        }
    }
    auto bins = telefam::core::quantize_waveform(
        input,
        static_cast<std::size_t>(bucket_count > 0 ? bucket_count : 24));
    jintArray out = env->NewIntArray(static_cast<jsize>(bins.size()));
    if (out != nullptr && !bins.empty()) {
        std::vector<jint> jbins(bins.begin(), bins.end());
        env->SetIntArrayRegion(out, 0, static_cast<jsize>(jbins.size()), jbins.data());
    }
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeSanitizeEmojiReaction(
    JNIEnv* env,
    jobject /* thiz */,
    jstring raw_emoji) {
    const char* raw = raw_emoji ? env->GetStringUTFChars(raw_emoji, nullptr) : nullptr;
    std::string out = telefam::core::sanitize_emoji_reaction(raw ? raw : "");
    if (raw) env->ReleaseStringUTFChars(raw_emoji, raw);
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_telefam_developersforrum_app_core_NativeCoreEngine_nativeSanitizeForwardLabel(
    JNIEnv* env,
    jobject /* thiz */,
    jstring raw_name) {
    const char* raw = raw_name ? env->GetStringUTFChars(raw_name, nullptr) : nullptr;
    std::string out = telefam::core::sanitize_forward_label(raw ? raw : "");
    if (raw) env->ReleaseStringUTFChars(raw_name, raw);
    return env->NewStringUTF(out.c_str());
}

}  // extern "C"
