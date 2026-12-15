#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

namespace telefam::core {

class SecureBuffer {
public:
    explicit SecureBuffer(std::size_t size);
    explicit SecureBuffer(const std::string& initial);
    ~SecureBuffer();

    SecureBuffer(const SecureBuffer&) = delete;
    SecureBuffer& operator=(const SecureBuffer&) = delete;
    SecureBuffer(SecureBuffer&& other) noexcept;
    SecureBuffer& operator=(SecureBuffer&& other) noexcept;

    uint8_t* data() noexcept { return buffer_.data(); }
    const uint8_t* data() const noexcept { return buffer_.data(); }
    std::size_t size() const noexcept { return buffer_.size(); }
    void zeroize() noexcept;

private:
    std::vector<uint8_t> buffer_;
};

struct CountryRule {
    std::string iso_code;
    std::string dial_code;
    std::string name;
    int min_national_digits;
    int max_national_digits;
    bool allow_leading_zero;
};

struct PhoneValidationResult {
    bool is_valid;
    std::string normalized_e164;
    std::string national_digits;
    std::string error_code;
};

bool constant_time_equals(const std::string& lhs, const std::string& rhs) noexcept;

bool verify_spki_pin(
    const std::string& presented_pin_sha256,
    const std::vector<std::string>& allowed_pins_sha256) noexcept;

std::string build_canonical_pop_payload(
    const std::string& http_method,
    const std::string& request_path,
    int64_t unix_timestamp_sec,
    const std::string& nonce,
    const std::string& body_sha256_hex);

const std::vector<CountryRule>& supported_countries();

PhoneValidationResult validate_and_normalize_phone(
    const std::string& iso_code,
    const std::string& raw_input);

std::vector<CountryRule> search_countries(const std::string& query);

enum class ImageMagicKind {
    UNKNOWN,
    JPEG,
    PNG,
    WEBP
};

struct ProfileSanitizationResult {
    bool is_valid;
    std::string sanitized;
    std::string error_code;
};

ImageMagicKind inspect_image_magic_bytes(const uint8_t* bytes, std::size_t length) noexcept;

ProfileSanitizationResult sanitize_username(const std::string& raw_username);

ProfileSanitizationResult sanitize_profile_text(const std::string& raw_text, std::size_t max_len, bool allow_empty);

bool validate_dob_min_age_13(int year, int month, int day, int current_year, int current_month, int current_day) noexcept;

std::string compute_safety_number_60(
    const std::string& local_user_id,
    const std::string& local_identity_b64,
    const std::string& remote_user_id,
    const std::string& remote_identity_b64);

ProfileSanitizationResult sanitize_chat_message(const std::string& raw_text, std::size_t max_len = 4096);

std::string sanitize_emoji_reaction(const std::string& raw_emoji);

std::string sanitize_forward_label(const std::string& raw_name);

std::vector<int> quantize_waveform(const std::vector<int>& samples, std::size_t bucket_count = 24);

}  // namespace telefam::core
