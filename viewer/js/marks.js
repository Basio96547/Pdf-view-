// Highlights, handwriting and read-aloud marks laid over the page. Positions are stored in PDF
// page units, so they stay on the same words at every zoom, rotation and margin trim.

/** Highlight colours, by name, as they are drawn over the page. */
export const HIGHLIGHT_COLORS = {
    yellow: "rgba(255, 214, 10, 0.42)",
    green: "rgba(52, 199, 89, 0.34)",
    blue: "rgba(10, 132, 255, 0.28)",
    pink: "rgba(255, 55, 95, 0.28)",
};

/**
 * Turns the selection's boxes on screen into rectangles in PDF units, one per line.
 *
 * @param {Array<{left: number, top: number, right: number, bottom: number}>} clientRects
 * @param {{left: number, top: number}} origin top-left corner of the page on screen
 * @param {(x: number, y: number) => number[]} toPdf converts page CSS pixels to PDF units
 * @returns {number[][]} [x1, y1, x2, y2] with x1 < x2 and y1 < y2
 */
export function selectionToPdfRects(clientRects, origin, toPdf) {
    const lines = mergeLineRects(clientRects.filter(function (r) {
        return r.right - r.left > 0.5 && r.bottom - r.top > 0.5;
    }));
    return lines.map(function (r) {
        const a = toPdf(r.left - origin.left, r.top - origin.top);
        const b = toPdf(r.right - origin.left, r.bottom - origin.top);
        return [
            Math.min(a[0], b[0]), Math.min(a[1], b[1]),
            Math.max(a[0], b[0]), Math.max(a[1], b[1]),
        ];
    });
}

/**
 * Joins boxes that sit on the same line (they overlap vertically by more than half) and next to
 * each other. Boxes far apart on a line, such as two columns or the two ends of a selection in a
 * line that mixes Arabic and English, stay apart: what lies between them is not selected.
 *
 * @param {Array<{left: number, top: number, right: number, bottom: number}>} rects
 * @returns {Array<{left: number, top: number, right: number, bottom: number}>}
 */
export function mergeLineRects(rects) {
    const lines = [];
    for (const r of rects.slice().sort((a, b) => a.top - b.top || a.left - b.left)) {
        const last = lines[lines.length - 1];
        if (last !== undefined) {
            const overlap = Math.min(last.bottom, r.bottom) - Math.max(last.top, r.top);
            if (overlap > Math.min(last.bottom - last.top, r.bottom - r.top) / 2) {
                last.top = Math.min(last.top, r.top);
                last.bottom = Math.max(last.bottom, r.bottom);
                last.boxes.push(r);
                continue;
            }
        }
        lines.push({ top: r.top, bottom: r.bottom, boxes: [r] });
    }
    return lines.flatMap(function ({ top, bottom, boxes }) {
        const out = [];
        for (const { left, right } of boxes.sort((a, b) => a.left - b.left)) {
            const last = out[out.length - 1];
            if (last !== undefined && left - last.right <= bottom - top) {
                last.right = Math.max(last.right, right);
            } else {
                out.push({ left, top, right, bottom });
            }
        }
        return out;
    });
}

/**
 * Converts a rectangle in PDF units to page CSS pixels.
 *
 * @param {number[]} rect [x1, y1, x2, y2]
 * @param {(rect: number[]) => number[]} toViewport viewport.convertToViewportRectangle
 * @returns {{left: number, top: number, width: number, height: number}}
 */
export function pdfRectToCss(rect, toViewport) {
    const v = toViewport(rect);
    const left = Math.min(v[0], v[2]);
    const top = Math.min(v[1], v[3]);
    return { left, top, width: Math.abs(v[2] - v[0]), height: Math.abs(v[3] - v[1]) };
}

/**
 * Whether a stroke passes within radius of a point. Points are flat [x0, y0, x1, y1, ...].
 *
 * @param {number[]} points
 * @param {number} x
 * @param {number} y
 * @param {number} radius
 * @returns {boolean}
 */
export function strokeHits(points, x, y, radius) {
    const r2 = radius * radius;
    if (points.length === 2) {
        return (points[0] - x) ** 2 + (points[1] - y) ** 2 <= r2;
    }
    for (let i = 0; i + 3 < points.length; i += 2) {
        if (segmentDistance2(points[i], points[i + 1], points[i + 2], points[i + 3], x, y) <= r2) {
            return true;
        }
    }
    return false;
}

function segmentDistance2(ax, ay, bx, by, px, py) {
    const dx = bx - ax;
    const dy = by - ay;
    const length2 = dx * dx + dy * dy;
    const t = length2 === 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / length2));
    const cx = ax + t * dx;
    const cy = ay + t * dy;
    return (px - cx) ** 2 + (py - cy) ** 2;
}

/**
 * Drops points closer than minDistance to the previous kept point, to keep strokes small.
 *
 * @param {number[]} points flat [x0, y0, x1, y1, ...]
 * @param {number} minDistance
 * @returns {number[]}
 */
export function thinPoints(points, minDistance) {
    if (points.length <= 4) {
        return points.slice();
    }
    const out = [points[0], points[1]];
    const min2 = minDistance * minDistance;
    for (let i = 2; i < points.length; i += 2) {
        const last = out.length - 2;
        const isEnd = i === points.length - 2;
        if (isEnd || (points[i] - out[last]) ** 2 + (points[i + 1] - out[last + 1]) ** 2 >= min2) {
            out.push(points[i], points[i + 1]);
        }
    }
    return out;
}


/**
 * What the pen changed, newest last, so that undo takes back the last change wherever it was
 * made. Each entry holds a page's strokes as they were before the change.
 */
export function createInkHistory(limit = 100) {
    const entries = [];
    return {
        record(page, strokes) {
            entries.push({ page, strokes: strokes.slice() });
            if (entries.length > limit) {
                entries.shift();
            }
        },
        take() {
            return entries.pop() ?? null;
        },
        clear() {
            entries.length = 0;
        },
    };
}
