/**
 * Finding the printed area of a page so that wide white margins can be trimmed away.
 */

/** A pixel counts as ink when its darkest channel is below this. */
const INK_THRESHOLD = 232;

/**
 * Bounds of the non-white content in RGBA pixel data, as {left, top, right, bottom} pixel edges
 * (right and bottom exclusive), or null when the page is blank. Rows and columns with only a
 * stray speck of ink are ignored.
 */
export function contentBounds(data, width, height) {
    const rows = new Uint32Array(height);
    const cols = new Uint32Array(width);
    for (let y = 0; y < height; y++) {
        let offset = y * width * 4;
        for (let x = 0; x < width; x++, offset += 4) {
            if (Math.min(data[offset], data[offset + 1], data[offset + 2]) < INK_THRESHOLD) {
                rows[y]++;
                cols[x]++;
            }
        }
    }
    const minRow = Math.max(2, Math.round(width * 0.003));
    const minCol = Math.max(2, Math.round(height * 0.003));
    let top = 0;
    while (top < height && rows[top] < minRow) top++;
    if (top === height) return null;
    let bottom = height;
    while (bottom > top && rows[bottom - 1] < minRow) bottom--;
    let left = 0;
    while (left < width && cols[left] < minCol) left++;
    let right = width;
    while (right > left && cols[right - 1] < minCol) right--;
    if (left >= right) return null;
    return { left, top, right, bottom };
}

/**
 * The page view box ([x1, y1, x2, y2] in PDF units, y up) trimmed to [bounds], which are pixels
 * of an unrotated rendering at [pixelsPerUnit]. Keeps a small margin around the content and
 * returns null when trimming would gain almost nothing.
 */
export function cropViewBox(view, bounds, pixelsPerUnit, margin = 0.025) {
    if (!bounds) return null;
    const [x1, y1, x2, y2] = view;
    const pageWidth = x2 - x1;
    const pageHeight = y2 - y1;
    const pad = margin * Math.max(pageWidth, pageHeight);
    const left = Math.max(x1, x1 + bounds.left / pixelsPerUnit - pad);
    const right = Math.min(x2, x1 + bounds.right / pixelsPerUnit + pad);
    const top = Math.min(y2, y2 - bounds.top / pixelsPerUnit + pad);
    const bottom = Math.max(y1, y2 - bounds.bottom / pixelsPerUnit - pad);
    if (right - left >= pageWidth * 0.96 && top - bottom >= pageHeight * 0.96) return null;
    return [left, bottom, right, top];
}
