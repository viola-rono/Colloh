#include "telefam_core.hpp"

#include <algorithm>
#include <cctype>
#include <sstream>

namespace telefam::core {

namespace {

void secure_wipe(volatile uint8_t* ptr, std::size_t len) noexcept {
    if (ptr == nullptr) return;
    for (std::size_t i = 0; i < len; ++i) {
        ptr[i] = 0;
    }
}

std::string to_lower_ascii(const std::string& input) {
    std::string out = input;
    std::transform(out.begin(), out.end(), out.begin(), [](unsigned char c) {
        return static_cast<char>(std::tolower(c));
    });
    return out;
}

std::string to_upper_ascii(const std::string& input) {
    std::string out = input;
    std::transform(out.begin(), out.end(), out.begin(), [](unsigned char c) {
        return static_cast<char>(std::toupper(c));
    });
    return out;
}

std::string digits_only(const std::string& input) {
    std::string out;
    out.reserve(input.size());
    for (unsigned char c : input) {
        if (std::isdigit(c)) {
            out.push_back(static_cast<char>(c));
        }
    }
    return out;
}

}  // namespace

SecureBuffer::SecureBuffer(std::size_t size) : buffer_(size, 0) {}

SecureBuffer::SecureBuffer(const std::string& initial)
    : buffer_(initial.begin(), initial.end()) {}

SecureBuffer::~SecureBuffer() {
    zeroize();
}

SecureBuffer::SecureBuffer(SecureBuffer&& other) noexcept
    : buffer_(std::move(other.buffer_)) {
    other.zeroize();
}

SecureBuffer& SecureBuffer::operator=(SecureBuffer&& other) noexcept {
    if (this != &other) {
        zeroize();
        buffer_ = std::move(other.buffer_);
        other.zeroize();
    }
    return *this;
}

void SecureBuffer::zeroize() noexcept {
    if (!buffer_.empty()) {
        secure_wipe(buffer_.data(), buffer_.size());
        buffer_.clear();
    }
}

bool constant_time_equals(const std::string& lhs, const std::string& rhs) noexcept {
    const std::size_t max_len = std::max(lhs.size(), rhs.size());
    volatile uint8_t diff = static_cast<uint8_t>(lhs.size() ^ rhs.size());
    for (std::size_t i = 0; i < max_len; ++i) {
        const uint8_t a = i < lhs.size() ? static_cast<uint8_t>(lhs[i]) : 0;
        const uint8_t b = i < rhs.size() ? static_cast<uint8_t>(rhs[i]) : 0;
        diff |= static_cast<uint8_t>(a ^ b);
    }
    return diff == 0;
}

bool verify_spki_pin(
    const std::string& presented_pin_sha256,
    const std::vector<std::string>& allowed_pins_sha256) noexcept {
    if (presented_pin_sha256.empty() || allowed_pins_sha256.empty()) {
        return false;
    }
    bool matched = false;
    for (const auto& candidate : allowed_pins_sha256) {
        if (constant_time_equals(presented_pin_sha256, candidate)) {
            matched = true;
        }
    }
    return matched;
}

std::string build_canonical_pop_payload(
    const std::string& http_method,
    const std::string& request_path,
    int64_t unix_timestamp_sec,
    const std::string& nonce,
    const std::string& body_sha256_hex) {
    std::ostringstream oss;
    oss << to_upper_ascii(http_method) << '\n'
        << request_path << '\n'
        << unix_timestamp_sec << '\n'
        << nonce << '\n'
        << to_lower_ascii(body_sha256_hex);
    return oss.str();
}

const std::vector<CountryRule>& supported_countries() {
    static const std::vector<CountryRule> kCountries = {
        {"KE", "+254", "Kenya", 9, 9, true},
        {"US", "+1", "United States", 10, 10, false},
        {"CA", "+1", "Canada", 10, 10, false},
        {"GB", "+44", "United Kingdom", 10, 10, true},
        {"NG", "+234", "Nigeria", 10, 10, true},
        {"ZA", "+27", "South Africa", 9, 9, true},
        {"UG", "+256", "Uganda", 9, 9, true},
        {"TZ", "+255", "Tanzania", 9, 9, true},
        {"RW", "+250", "Rwanda", 9, 9, true},
        {"ET", "+251", "Ethiopia", 9, 9, true},
        {"GH", "+233", "Ghana", 9, 9, true},
        {"IN", "+91", "India", 10, 10, false},
        {"DE", "+49", "Germany", 10, 11, true},
        {"FR", "+33", "France", 9, 9, true},
        {"BR", "+55", "Brazil", 10, 11, false},
        {"JP", "+81", "Japan", 10, 10, true},
        {"AU", "+61", "Australia", 9, 9, true},
        {"AE", "+971", "United Arab Emirates", 9, 9, true},
        {"SG", "+65", "Singapore", 8, 8, false},
    };
    return kCountries;
}

PhoneValidationResult validate_and_normalize_phone(
    const std::string& iso_code,
    const std::string& raw_input) {
    const std::string upper_iso = to_upper_ascii(iso_code);
    const auto& countries = supported_countries();
    auto it = std::find_if(countries.begin(), countries.end(), [&](const CountryRule& r) {
        return r.iso_code == upper_iso;
    });
    if (it == countries.end()) {
        return {false, "", "", "UNSUPPORTED_COUNTRY"};
    }

    std::string digits = digits_only(raw_input);
    const std::string dial_digits = digits_only(it->dial_code);
    if (digits.rfind(dial_digits, 0) == 0 && digits.size() > dial_digits.size()) {
        digits = digits.substr(dial_digits.size());
    }
    if (it->allow_leading_zero && !digits.empty() && digits.front() == '0') {
        digits.erase(digits.begin());
    }

    if (static_cast<int>(digits.size()) < it->min_national_digits ||
        static_cast<int>(digits.size()) > it->max_national_digits) {
        return {false, "", digits, "INVALID_LENGTH"};
    }

    return {true, it->dial_code + digits, digits, ""};
}

std::vector<CountryRule> search_countries(const std::string& query) {
    const std::string needle = to_lower_ascii(query);
    if (needle.empty()) {
        return supported_countries();
    }
    std::vector<CountryRule> results;
    for (const auto& entry : supported_countries()) {
        if (to_lower_ascii(entry.name).find(needle) != std::string::npos ||
            to_lower_ascii(entry.iso_code).find(needle) != std::string::npos ||
            entry.dial_code.find(needle) != std::string::npos) {
            results.push_back(entry);
        }
    }
    return results;
}

ImageMagicKind inspect_image_magic_bytes(const uint8_t* bytes, std::size_t length) noexcept {
    if (bytes == nullptr || length < 12) {
        return ImageMagicKind::UNKNOWN;
    }
    // JPEG: FF D8 FF
    if (bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF) {
        return ImageMagicKind::JPEG;
    }
    // PNG: 89 50 4E 47 0D 0A 1A 0A
    if (bytes[0] == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47 &&
        bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
        return ImageMagicKind::PNG;
    }
    // WEBP: "RIFF" .... "WEBP"
    if (bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F' &&
        bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
        return ImageMagicKind::WEBP;
    }
    return ImageMagicKind::UNKNOWN;
}

ProfileSanitizationResult sanitize_username(const std::string& raw_username) {
    std::string out;
    out.reserve(24);
    for (unsigned char c : raw_username) {
        if (c == '@' && out.empty()) continue;
        char lc = static_cast<char>(std::tolower(c));
        if ((lc >= 'a' && lc <= 'z') || (lc >= '0' && lc <= '9') || lc == '_') {
            out.push_back(lc);
            if (out.size() == 24) break;
        }
    }
    if (out.size() < 3) {
        return {false, out, "USERNAME_TOO_SHORT"};
    }
    return {true, out, ""};
}

ProfileSanitizationResult sanitize_profile_text(const std::string& raw_text, std::size_t max_len, bool allow_empty) {
    std::string out;
    out.reserve(std::min(raw_text.size(), max_len));
    bool prev_space = false;
    for (unsigned char c : raw_text) {
        // Strip control characters and angle brackets (<, >) to neutralize injection/XSS payloads
        if (c < 0x20 && c != '\n') continue;
        if (c == 0x7F || c == '<' || c == '>') continue;
        if (c == ' ' || c == '\t') {
            if (!out.empty() && !prev_space && out.size() < max_len) {
                out.push_back(' ');
            }
            prev_space = true;
            continue;
        }
        prev_space = false;
        if (out.size() < max_len) {
            out.push_back(static_cast<char>(c));
        }
    }
    while (!out.empty() && (out.back() == ' ' || out.back() == '\n')) {
        out.pop_back();
    }
    if (!allow_empty && out.empty()) {
        return {false, "", "TEXT_REQUIRED"};
    }
    return {true, out, ""};
}

bool validate_dob_min_age_13(
    int year,
    int month,
    int day,
    int current_year,
    int current_month,
    int current_day) noexcept {
    if (year < 1900 || month < 1 || month > 12 || day < 1 || day > 31) {
        return false;
    }
    static constexpr int kDaysInMonth[] = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
    bool is_leap = (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0);
    int max_day = kDaysInMonth[month - 1] + (month == 2 && is_leap ? 1 : 0);
    if (day > max_day) return false;

    int age = current_year - year;
    if (current_month < month || (current_month == month && current_day < day)) {
        age -= 1;
    }
    return age >= 13 && age <= 120;
}

namespace {

std::vector<uint8_t> sha256_bytes(const std::vector<uint8_t>& input) {
    static constexpr uint32_t k[64] = {
        0x428a2f98U, 0x71374491U, 0xb5c0fbcfU, 0xe9b5dba5U, 0x3956c25bU, 0x59f111f1U, 0x923f82a4U, 0xab1c5ed5U,
        0xd807aa98U, 0x12835b01U, 0x243185beU, 0x550c7dc3U, 0x72be5d74U, 0x80deb1feU, 0x9bdc06a7U, 0xc19bf174U,
        0xe49b69c1U, 0xefbe4786U, 0x0fc19dc6U, 0x240ca1ccU, 0x2de92c6fU, 0x4a7484aaU, 0x5cb0a9dcU, 0x76f988daU,
        0x983e5152U, 0xa831c66dU, 0xb00327c8U, 0xbf597fc7U, 0xc6e00bf3U, 0xd5a79147U, 0x06ca6351U, 0x14292967U,
        0x27b70a85U, 0x2e1b2138U, 0x4d2c6dfcU, 0x53380d13U, 0x650a7354U, 0x766a0abbU, 0x81c2c92eU, 0x92722c85U,
        0xa2bfe8a1U, 0xa81a664bU, 0xc24b8b70U, 0xc76c51a3U, 0xd192e819U, 0xd6990624U, 0xf40e3585U, 0x106aa070U,
        0x19a4c116U, 0x1e376c08U, 0x2748774cU, 0x34b0bcb5U, 0x391c0cb3U, 0x4ed8aa4aU, 0x5b9cca4fU, 0x682e6ff3U,
        0x748f82eeU, 0x78a5636fU, 0x84c87814U, 0x8cc70208U, 0x90befffaU, 0xa4506cebU, 0xbef9a3f7U, 0xc67178f2U
    };
    auto rotr = [](uint32_t x, uint32_t n) -> uint32_t {
        return (x >> n) | (x << (32U - n));
    };

    uint32_t state[8] = {
        0x6a09e667U, 0xbb67ae85U, 0x3c6ef372U, 0xa54ff53aU,
        0x510e527fU, 0x9b05688cU, 0x1f83d9abU, 0x5be0cd19U
    };

    std::vector<uint8_t> padded = input;
    uint64_t bit_len = static_cast<uint64_t>(input.size()) * 8ULL;
    padded.push_back(0x80);
    while ((padded.size() % 64U) != 56U) {
        padded.push_back(0x00);
    }
    for (int i = 7; i >= 0; --i) {
        padded.push_back(static_cast<uint8_t>((bit_len >> (i * 8)) & 0xFFU));
    }

    for (std::size_t chunk = 0; chunk < padded.size(); chunk += 64U) {
        uint32_t w[64]{};
        for (int i = 0; i < 16; ++i) {
            std::size_t idx = chunk + static_cast<std::size_t>(i * 4);
            w[i] = (static_cast<uint32_t>(padded[idx]) << 24) |
                   (static_cast<uint32_t>(padded[idx + 1]) << 16) |
                   (static_cast<uint32_t>(padded[idx + 2]) << 8) |
                   static_cast<uint32_t>(padded[idx + 3]);
        }
        for (int i = 16; i < 64; ++i) {
            uint32_t s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >> 3);
            uint32_t s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >> 10);
            w[i] = w[i - 16] + s0 + w[i - 7] + s1;
        }
        uint32_t a = state[0], b = state[1], c = state[2], d = state[3];
        uint32_t e = state[4], f = state[5], g = state[6], h = state[7];
        for (int i = 0; i < 64; ++i) {
            uint32_t S1 = rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25);
            uint32_t ch = (e & f) ^ ((~e) & g);
            uint32_t temp1 = h + S1 + ch + k[i] + w[i];
            uint32_t S0 = rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22);
            uint32_t maj = (a & b) ^ (a & c) ^ (b & c);
            uint32_t temp2 = S0 + maj;
            h = g; g = f; f = e; e = d + temp1;
            d = c; c = b; b = a; a = temp1 + temp2;
        }
        state[0] += a; state[1] += b; state[2] += c; state[3] += d;
        state[4] += e; state[5] += f; state[6] += g; state[7] += h;
    }

    std::vector<uint8_t> digest(32, 0);
    for (int i = 0; i < 8; ++i) {
        digest[i * 4 + 0] = static_cast<uint8_t>((state[i] >> 24) & 0xFFU);
        digest[i * 4 + 1] = static_cast<uint8_t>((state[i] >> 16) & 0xFFU);
        digest[i * 4 + 2] = static_cast<uint8_t>((state[i] >> 8) & 0xFFU);
        digest[i * 4 + 3] = static_cast<uint8_t>(state[i] & 0xFFU);
    }
    return digest;
}

}  // namespace

std::string compute_safety_number_60(
    const std::string& local_user_id,
    const std::string& local_identity_b64,
    const std::string& remote_user_id,
    const std::string& remote_identity_b64) {
    if (local_user_id.empty() || local_identity_b64.empty() ||
        remote_user_id.empty() || remote_identity_b64.empty()) {
        return std::string(60, '0');
    }
    const std::string pair_a = local_user_id + ":" + local_identity_b64;
    const std::string pair_b = remote_user_id + ":" + remote_identity_b64;
    const std::string ordered = (pair_a < pair_b) ? (pair_a + "|" + pair_b) : (pair_b + "|" + pair_a);
    std::vector<uint8_t> hash = sha256_bytes(std::vector<uint8_t>(ordered.begin(), ordered.end()));

    std::ostringstream oss;
    for (int round = 0; round < 12; ++round) {
        std::size_t idx = static_cast<std::size_t>((round * 2) % 29);
        uint32_t chunk = (static_cast<uint32_t>(hash[idx]) << 16) |
                         (static_cast<uint32_t>(hash[idx + 1]) << 8) |
                         static_cast<uint32_t>(hash[idx + 2]);
        uint32_t block = chunk % 100000U;
        oss.width(5);
        oss.fill('0');
        oss << block;
        if (round == 5) {
            hash = sha256_bytes(hash);
        }
    }
    return oss.str().substr(0, 60);
}

ProfileSanitizationResult sanitize_chat_message(const std::string& raw_text, std::size_t max_len) {
    std::string out;
    out.reserve(std::min(raw_text.size(), max_len));
    for (unsigned char c : raw_text) {
        if (c < 0x20 && c != '\n') continue;
        if (c == 0x7F || c == '<' || c == '>') continue;
        if (out.size() < max_len) {
            out.push_back(static_cast<char>(c));
        }
    }
    while (!out.empty() && (out.back() == ' ' || out.back() == '\n' || out.back() == '\t')) {
        out.pop_back();
    }
    if (out.empty()) {
        return {false, "", "EMPTY_MESSAGE"};
    }
    return {true, out, ""};
}

std::vector<int> quantize_waveform(const std::vector<int>& samples, std::size_t bucket_count) {
    if (bucket_count == 0) return {};
    if (samples.empty()) {
        return std::vector<int>(bucket_count, 18);
    }
    std::vector<int> out;
    out.reserve(bucket_count);
    for (std::size_t b = 0; b < bucket_count; ++b) {
        std::size_t start = (b * samples.size()) / bucket_count;
        std::size_t end = std::max(start + 1, ((b + 1) * samples.size()) / bucket_count);
        end = std::min(end, samples.size());
        int peak = 0;
        for (std::size_t i = start; i < end; ++i) {
            int val = samples[i] < 0 ? -samples[i] : samples[i];
            if (val > peak) peak = val;
        }
        int scaled = std::max(12, std::min(100, peak));
        out.push_back(scaled);
    }
    return out;
}

std::string sanitize_emoji_reaction(const std::string& raw_emoji) {
    std::string out;
    out.reserve(16);
    std::size_t i = 0;
    while (i < raw_emoji.size()) {
        unsigned char c = static_cast<unsigned char>(raw_emoji[i]);
        if (c < 0x20 || c == 0x7F || c == ' ' || c == '\t' || c == '<' || c == '>') {
            ++i;
            continue;
        }
        std::size_t seq_len = 1;
        if ((c & 0xE0) == 0xC0) seq_len = 2;
        else if ((c & 0xF0) == 0xE0) seq_len = 3;
        else if ((c & 0xF8) == 0xF0) seq_len = 4;
        if (i + seq_len > raw_emoji.size() || out.size() + seq_len > 16) {
            break;
        }
        out.append(raw_emoji, i, seq_len);
        i += seq_len;
    }
    return out;
}

std::string sanitize_forward_label(const std::string& raw_name) {
    auto res = sanitize_profile_text(raw_name, 64, true);
    return res.is_valid ? res.sanitized : "";
}

}  // namespace telefam::core
