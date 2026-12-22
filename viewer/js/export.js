// Turns the app's highlights and handwriting into real PDF annotations, so that a saved copy shows
// them in any PDF reader. pdf.js writes them when the document is saved (saveDocument).

// pdf.js AnnotationEditorType values.
const HIGHLIGHT = 9;
const INK = 15;

const HIGHLIGHT_RGB = {
    yellow: [255, 214, 10],
    green: [52, 199, 89],
    blue: [10, 132, 255],
    pink: [255, 55, 95],
};

const INK_RGB = {
    black: [28, 28, 30],
    blue: [10, 91, 216],
    red: [215, 0, 21],
    green: [30, 142, 62],
    yellow: [255, 214, 10],
};

function bounds(points, margin) {
    let minX = Infinity;
    let minY = Infinity;
    let maxX = -Infinity;
    let maxY = -Infinity;
    for (let i = 0; i < points.length; i += 2) {
        minX = Math.min(minX, points[i]);
        maxX = Math.max(maxX, points[i]);
        minY = Math.min(minY, points[i + 1]);
        maxY = Math.max(maxY, points[i + 1]);
    }
    return [minX - margin, minY - margin, maxX + margin, maxY + margin];
}

/** A highlight as the annotation pdf.js expects, or null when it covers nothing. */
export function highlightAnnotation(highlight, pageIndex) {
    const rects = (highlight.rects || []).filter((r) => r.length === 4);
    if (rects.length === 0) {
        return null;
    }
    const quadPoints = [];
    const outlines = [];
    const corners = [];
    for (const [a, b, c, d] of rects) {
        const [left, right] = [Math.min(a, c), Math.max(a, c)];
        const [bottom, top] = [Math.min(b, d), Math.max(b, d)];
        quadPoints.push(left, top, right, top, left, bottom, right, bottom);
        outlines.push([left, bottom, left, top, right, top, right, bottom]);
        corners.push(left, bottom, right, top);
    }
    return {
        annotationType: HIGHLIGHT,
        pageIndex,
        rotation: 0,
        color: HIGHLIGHT_RGB[highlight.color] || HIGHLIGHT_RGB.yellow,
        opacity: 0.4,
        quadPoints,
        outlines,
        rect: bounds(corners, 0),
    };
}

/** One pen stroke as an ink annotation, or null when it has no points. */
export function inkAnnotation(stroke, pageIndex) {
    const points = stroke.points || [];
    if (points.length < 2) {
        return null;
    }
    const thickness = stroke.width || 1.4;
    // pdf.js wants each point as a line segment: four unused numbers, then the point.
    const line = [];
    for (let i = 0; i < points.length; i += 2) {
        line.push(NaN, NaN, NaN, NaN, points[i], points[i + 1]);
    }
    return {
        annotationType: INK,
        pageIndex,
        rotation: 0,
        color: INK_RGB[stroke.color] || INK_RGB.black,
        thickness,
        opacity: stroke.tool === "highlighter" ? 0.38 : 1,
        paths: { lines: [line], points: [points.slice()] },
        rect: bounds(points, thickness),
    };
}

/**
 * The bytes of [pdfDoc] with the notes added. The open document is left as it was.
 * @param {(page: number) => {highlights: object[], strokes: object[]}} notesOf
 */
export async function saveWithNotes(pdfDoc, notesOf) {
    const storage = pdfDoc.annotationStorage;
    const keys = [];
    const add = (annotation) => {
        if (annotation !== null) {
            const key = `pdfjs_internal_editor_${keys.length}`;
            keys.push(key);
            storage.setValue(key, annotation);
        }
    };
    try {
        for (let page = 1; page <= pdfDoc.numPages; page++) {
            const { highlights, strokes } = notesOf(page);
            highlights.forEach((h) => add(highlightAnnotation(h, page - 1)));
            strokes.forEach((s) => add(inkAnnotation(s, page - 1)));
        }
        return await pdfDoc.saveDocument();
    } finally {
        keys.forEach((key) => storage.remove(key));
    }
}
