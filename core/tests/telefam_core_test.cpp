#include "telefam_core.hpp"
#include <cassert>
#include <iostream>

int main() {
    using namespace telefam::core;

    assert(constant_time_equals("sha256/abc123", "sha256/abc123"));
    assert(!constant_time_equals("sha256/abc123", "sha256/abc124"));
    assert(!constant_time_equals("short", "longer"));

    std::vector<std::string> pins = {"sha256/PrimaryPin==", "sha256/BackupPin=="};
    assert(verify_spki_pin("sha256/BackupPin==", pins));
    assert(!verify_spki_pin("sha256/AttackerPin==", pins));

    auto ke_ok = validate_and_normalize_phone("KE", "0712 345 678");
    assert(ke_ok.is_valid);
    assert(ke_ok.normalized_e164 == "+254712345678");

    auto ke_bad = validate_and_normalize_phone("KE", "71234");
    assert(!ke_bad.is_valid);

    auto us_ok = validate_and_normalize_phone("US", "(415) 555-0199");
    assert(us_ok.is_valid);
    assert(us_ok.normalized_e164 == "+14155550199");

    auto search = search_countries("kenya");
    assert(!search.empty() && search.front().iso_code == "KE");

    std::string pop = build_canonical_pop_payload("post", "/v1/auth/refresh", 1734115200, "nonce-1", "ABCD");
    assert(pop == "POST\n/v1/auth/refresh\n1734115200\nnonce-1\nabcd");

    const uint8_t jpeg[12] = {0xFF, 0xD8, 0xFF, 0xE0, 0, 0, 0, 0, 0, 0, 0, 0};
    const uint8_t svg[12] = {'<', 's', 'v', 'g', ' ', 'x', 'm', 'l', 'n', 's', '=', '"'};
    assert(inspect_image_magic_bytes(jpeg, 12) == ImageMagicKind::JPEG);
    assert(inspect_image_magic_bytes(svg, 12) == ImageMagicKind::UNKNOWN);

    auto u_ok = sanitize_username("@Tele_283838!");
    assert(u_ok.is_valid && u_ok.sanitized == "tele_283838");
    assert(!sanitize_username("ab").is_valid);

    auto bio = sanitize_profile_text("Hello <script>world</script>", 160, true);
    assert(bio.is_valid && bio.sanitized == "Hello scriptworld/script");

    assert(validate_dob_min_age_13(2013, 12, 13, 2026, 12, 13));
    assert(!validate_dob_min_age_13(2013, 12, 14, 2026, 12, 13));

    std::string fp_ab = compute_safety_number_60("u-1", "keyA==", "u-2", "keyB==");
    std::string fp_ba = compute_safety_number_60("u-2", "keyB==", "u-1", "keyA==");
    assert(fp_ab.size() == 60);
    assert(fp_ab == fp_ba);
    for (char ch : fp_ab) {
        assert(ch >= '0' && ch <= '9');
    }

    auto chat_ok = sanitize_chat_message("Hey <script>there</script>   ", 500);
    assert(chat_ok.is_valid && chat_ok.sanitized == "Hey scriptthere/script");
    assert(!sanitize_chat_message("   \n  ", 500).is_valid);

    auto bins = quantize_waveform({5, 50, 95, 25}, 24);
    assert(bins.size() == 24);
    for (int v : bins) {
        assert(v >= 12 && v <= 100);
    }

    assert(sanitize_emoji_reaction(" 🔥 <x>\n ") == "🔥x");
    assert(sanitize_emoji_reaction("❤️").size() <= 16);
    assert(sanitize_forward_label("  Jane <Beauty>  ") == "Jane Beauty");

    std::cout << "All telefam_core C++ tests passed.\n";
    return 0;
}
