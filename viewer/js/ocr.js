// Text recognized by OCR on the rendered page is laid over the page as invisible, selectable text
// so words inside pictures can be selected like normal PDF text.

/**
 * @typedef {{text: string, x: number, y: number, w: number, h: number}} OcrLine
 * Box coordinates are fractions (0..1) of the rendered page image.
 */

/**
 * Area of the intersection of two rectangles given as {left, top, right, bottom}.
 *
 * @returns {number}
 */
export function intersectionArea(a, b) {
    const width = Math.min(a.right, b.right) - Math.max(a.left, b.left);
    const height = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
    return width > 0 && height > 0 ? width * height : 0;
}

/**
 * Drops OCR lines that sit on text the PDF already has, so only text inside pictures is added.
 *
 * @param {OcrLine[]} lines
 * @param {Array<{left: number, top: number, right: number, bottom: number}>} textRects
 *     existing text boxes, in the same fraction coordinates as the lines
 * @param {number} [maxCovered] share of a line that may overlap existing text
 * @returns {OcrLine[]}
 */
export function dropCoveredLines(lines, textRects, maxCovered = 0.5) {
    return lines.filter(function (line) {
        const box = { left: line.x, top: line.y, right: line.x + line.w, bottom: line.y + line.h };
        const area = line.w * line.h;
        if (area <= 0) {
            return false;
        }
        let covered = 0;
        for (const rect of textRects) {
            covered += intersectionArea(box, rect);
        }
        return covered / area <= maxCovered;
    });
}

/**
 * Validates OCR lines received from the app and keeps the usable ones.
 *
 * @param {unknown} value
 * @returns {OcrLine[]}
 */
export function parseOcrLines(value) {
    if (!Array.isArray(value)) {
        return [];
    }
    const inRange = (n) => typeof n === "number" && Number.isFinite(n) && n >= 0 && n <= 1;
    return value.filter(function (line) {
        return line !== null && typeof line === "object" &&
            typeof line.text === "string" && line.text.trim() !== "" &&
            inRange(line.x) && inRange(line.y) && inRange(line.w) && inRange(line.h) &&
            line.w > 0 && line.h > 0;
    });
}

/**
 * Fills the OCR layer with one transparent span per line, sized to the layer.
 *
 * @param {HTMLElement} layer
 * @param {OcrLine[]} lines
 * @param {number} width layer width in CSS pixels
 * @param {number} height layer height in CSS pixels
 * @param {(text: string, fontSize: number) => number} measure natural text width at a font size
 */
export function fillOcrLayer(layer, lines, width, height, measure) {
    layer.replaceChildren();
    for (const line of lines) {
        const span = document.createElement("span");
        span.textContent = line.text;
        span.dir = "auto";
        const fontSize = Math.max(1, line.h * height * 0.85);
        const natural = measure(line.text, fontSize);
        const target = line.w * width;
        span.style.left = (line.x * 100) + "%";
        span.style.top = (line.y * 100) + "%";
        span.style.fontSize = fontSize + "px";
        span.style.lineHeight = (line.h * height) + "px";
        if (natural > 0) {
            span.style.transform = `scaleX(${target / natural})`;
        }
        layer.append(span);
        // A line break keeps lines apart when the selection is copied.
        layer.append(document.createElement("br"));
    }
}
