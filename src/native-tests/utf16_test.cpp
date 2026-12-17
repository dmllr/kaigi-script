#include "text/utf16.h"

#include <gtest/gtest.h>

TEST(Utf16Test, RoundTripsAsciiJapaneseAndSurrogatePairs) {
    const std::string original = "Hello 会議 🎙️ 世界";
    const auto utf16 = kaigiscript::text::utf8ToUtf16(original);
    const auto back = kaigiscript::text::utf16ToUtf8(utf16);
    EXPECT_EQ(original, back);
}

TEST(Utf16Test, ReplacesInvalidBytesWithReplacementChar) {
    const std::string malformed = std::string("a") + "\xFF" + "b";
    const auto utf16 = kaigiscript::text::utf8ToUtf16(malformed);
    EXPECT_EQ(utf16.size(), 3u);
    EXPECT_EQ(utf16[1], u'\uFFFD');
}
