// Helpers used by the AI assistant: extracting readable page text and exporting the rendered page
// as a compact image for vision models.

import { piecesFromTextItems, readingText } from "./text.js";

/**
 * Joins pdf.js text items into readable text in reading order, keeping line breaks (see text.js:
 * Arabic pages drawn letter by letter come back as words).
 *
 * @param {Array<{str?: string, hasEOL?: boolean, transform?: number[], width?: number, height?: number}>} items
 * @returns {string}
 */
export function joinTextItems(items) {
    return readingText(piecesFromTextItems(items)).text
        .replace(/[ \t]+\n/g, "\n")
        .replace(/ {2,}/g, " ")
        .replace(/\n{3,}/g, "\n\n")
        .trim();
}

/**
 * Scales a size down so that its longest side is at most maxSide. Never scales up.
 *
 * @param {number} width
 * @param {number} height
 * @param {number} maxSide
 * @returns {{width: number, height: number}}
 */
export function fitSize(width, height, maxSide) {
    const longest = Math.max(width, height);
    const scale = longest > maxSide ? maxSide / longest : 1;
    return {
        width: Math.max(1, Math.round(width * scale)),
        height: Math.max(1, Math.round(height * scale)),
    };
}
