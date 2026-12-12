#pragma once

#include <cstddef>
#include <string>

namespace pdfai {

// Length of the longest prefix of `text` that ends on a complete UTF-8 character. Tokens can end in
// the middle of a multi-byte character (common for Arabic), so the incomplete tail is kept until
// the next token completes it.
inline size_t complete_utf8_prefix(const std::string &text) {
    const size_t size = text.size();
    // A UTF-8 character is at most 4 bytes, so only the last 3 bytes can start an incomplete one.
    for (size_t back = 1; back <= 3 && back <= size; back++) {
        const auto byte = static_cast<unsigned char>(text[size - back]);
        if ((byte & 0xC0) == 0x80) {
            continue;  // continuation byte, keep looking for the lead byte
        }
        size_t needed = 1;
        if ((byte & 0xE0) == 0xC0) {
            needed = 2;
        } else if ((byte & 0xF0) == 0xE0) {
            needed = 3;
        } else if ((byte & 0xF8) == 0xF0) {
            needed = 4;
        }
        return back >= needed ? size : size - back;
    }
    return size;
}

}  // namespace pdfai
