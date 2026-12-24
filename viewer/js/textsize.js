// How large the text of a page is, to tell the reader when it is too small to read with ease.

/** Height of the small letters (x) as a part of the font size: 0.45 in Times, 0.52 in Helvetica. */
const X_HEIGHT_OF_SIZE = 0.48;
/** Pages with fewer letters are pictures or title slides, for which there is nothing to say. */
const MIN_LETTERS = 40;

/**
 * Typical height of the small letters of a page in PDF units, from its pdf.js text items: that of
 * the size most of the letters are set in, whatever the headings and footnotes are. 0 for a page
 * with (almost) no text, such as a scan.
 *
 * @param {Array<{str?: string, transform?: number[]}>} items
 */
export function typicalXHeight(items) {
    const sizes = [];
    let letters = 0;
    for (const { str, transform } of items) {
        const count = str?.replace(/\s/g, "").length ?? 0;
        // The length of the text's upward direction, which is the size for turned text as well.
        const size = count > 0 ? Math.hypot(transform[2], transform[3]) : 0;
        if (size > 0) {
            sizes.push({ size, count });
            letters += count;
        }
    }
    if (letters < MIN_LETTERS) {
        return 0;
    }
    sizes.sort((a, b) => a.size - b.size);
    let seen = 0;
    const middle = sizes.find(({ count }) => (seen += count) >= letters / 2);
    return middle.size * X_HEIGHT_OF_SIZE;
}
