// One correction to pdf.js, made while the viewer is built.
//
// pdf.js collects the letters of a right to left piece in screen order and then turns the whole
// piece around. A glyph that stands for several letters (لا, or في in some fonts) already names them
// in reading order, so its letters came out swapped: "لا تفيد" was copied, searched and read aloud
// as "ال تفيد". Such a glyph is now turned first, and comes out right.

const GLYPH_TEXT = "const glyphUnicode = glyph.unicode;";
const RTL_LETTERS = "/^[\\u0590-\\u08FF\\uFB1D-\\uFDFF\\uFE70-\\uFEFC]{2,}$/";

/**
 * @param {string} source text of pdf.worker.mjs
 * @returns {string}
 */
export function patchPdfWorker(source) {
    if (source.split(GLYPH_TEXT).length !== 2) {
        throw new Error("pdf.js changed: check the Arabic ligature correction in pdfjs_patch.js");
    }
    return source.replace(GLYPH_TEXT, () =>
        `const glyphUnicode = !font.vertical && ${RTL_LETTERS}.test(glyph.unicode) ` +
        "? Array.from(glyph.unicode).reverse().join(\"\") : glyph.unicode;");
}
