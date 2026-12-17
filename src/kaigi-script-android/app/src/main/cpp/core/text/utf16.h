#pragma once

#include <string>
#include <string_view>

namespace kaigiscript::text {

std::u16string utf8ToUtf16(std::string_view utf8);
std::string utf16ToUtf8(std::u16string_view utf16);

}  // namespace kaigiscript::text
