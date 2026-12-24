// Keeps a text selection on the page steady. The text layer is a pile of absolutely placed spans
// with gaps between them, and without a guard the browser jumps to the end of the page (or the
// start) as soon as a handle is dragged over a gap. The usual cure, as in the pdf.js viewer, is a
// "selecting" layer: an invisible block that sits next to the selection edge and catches the
// pointer in the gaps, so the selection stays on the nearest text.

import { mergeLineRects } from "./marks.js";
import { readingText, spanPiece } from "./text.js";

const START_TO_START = 0;
const END_TO_END = 2;
const TEXT_NODE = 3;

/**
 * Whether the start of [range] is the edge that moved since [previous]: the end stayed where it was.
 * @param {{compareBoundaryPoints: Function}} range
 * @param {{compareBoundaryPoints?: Function}|null} previous
 */
export function movesStart(range, previous) {
    if (previous === null) {
        return false;
    }
    return range.compareBoundaryPoints(END_TO_END, previous) === 0 &&
        range.compareBoundaryPoints(START_TO_START, previous) !== 0;
}

/** The element a selection edge sits in, stepping back over an end that touches nothing. */
export function edgeElement(range, atStart) {
    let node = atStart ? range.startContainer : range.endContainer;
    if (node.nodeType === TEXT_NODE) {
        node = node.parentNode;
    }
    if (!atStart && range.endOffset === 0) {
        // The end is at the very start of a node: the text it covers ends in the previous one.
        let guard = 0;
        do {
            while (node && !node.previousSibling && guard++ < 50) {
                node = node.parentNode;
            }
            node = node?.previousSibling ?? null;
        } while (node && node.childNodes.length === 0 && guard++ < 50);
    }
    return node;
}

/**
 * One bar per line from the boxes of the selected characters. Arabic PDFs often place every letter
 * and every vowel mark in its own box, each a little higher or lower; painted one by one they look
 * like a broken comb. Boxes that are mostly on the same line become one even bar.
 * @param {{left: number, top: number, right: number, bottom: number}[]} rects
 */
export function selectionBars(rects) {
    const boxes = rects.filter((r) => r.right - r.left > 0.5 && r.bottom - r.top > 0.5);
    if (boxes.length === 0) {
        return [];
    }
    // Ignore boxes far taller than a typical letter (a stray block or a whole-page element).
    const heights = boxes.map((r) => r.bottom - r.top).sort((a, b) => a - b);
    const typical = heights[Math.floor(heights.length / 2)];
    const sized = boxes.filter((r) => r.bottom - r.top <= typical * 3);
    // Letters make the lines; small boxes (vowel marks above or below a letter) only widen the
    // line they belong to, so every bar keeps the height of its letters.
    const isMark = (r) => r.bottom - r.top < typical * 0.6;
    const lines = mergeLineRects(sized.filter((r) => !isMark(r)));
    for (const mark of sized.filter(isMark)) {
        const middle = (mark.top + mark.bottom) / 2;
        let best = null;
        let bestDistance = typical;
        for (const line of lines) {
            const distance = middle < line.top ? line.top - middle : Math.max(0, middle - line.bottom);
            if (distance <= bestDistance) {
                best = line;
                bestDistance = distance;
            }
        }
        if (best !== null) {
            best.left = Math.min(best.left, mark.left);
            best.right = Math.max(best.right, mark.right);
        }
    }
    // A little padding so the bars of one paragraph read as a block.
    return lines.map((r) => ({
        left: r.left - 1,
        top: r.top - 1,
        right: r.right + 1,
        bottom: r.bottom + 1,
    }));
}

/** Screen boxes of the characters [range] covers inside [root], text only (no element boxes). */
export function characterRects(doc, range, root) {
    const rects = [];
    const walker = doc.createTreeWalker(root, 4);
    for (let node = walker.nextNode(); node !== null; node = walker.nextNode()) {
        if (!range.intersectsNode(node)) {
            continue;
        }
        const part = doc.createRange();
        part.setStart(node, node === range.startContainer ? range.startOffset : 0);
        part.setEnd(node, node === range.endContainer ? range.endOffset : node.length);
        for (const r of part.getClientRects()) {
            rects.push({ left: r.left, top: r.top, right: r.right, bottom: r.bottom });
        }
    }
    return rects;
}

/**
 * Starts guarding selections made in text layers.
 * @param {Document} doc
 * @returns {() => void} stops guarding
 */
export function guardSelection(doc) {
    /** @type {WeakMap<Element, HTMLElement>} */
    const catchers = new WeakMap();
    let active = new Set();
    let previous = null;

    // Our own selection colour: even bars per line, drawn over the page (see selectionBars). They
    // are placed in fractions of their page, so they stay on the words when the page is zoomed.
    let painted = [];
    function clearPaint() {
        for (const paint of painted) {
            paint.remove();
        }
        painted = [];
    }
    function paintRange(range) {
        clearPaint();
        for (const page of doc.querySelectorAll(".page")) {
            if (!range.intersectsNode(page)) {
                continue;
            }
            const box = page.getBoundingClientRect();
            const paint = doc.createElement("div");
            paint.className = "selectionPaint";
            paint.append(...selectionBars(characterRects(doc, range, page)).map(function (r) {
                const bar = doc.createElement("div");
                bar.style.left = ((r.left - box.left) / box.width * 100) + "%";
                bar.style.top = ((r.top - box.top) / box.height * 100) + "%";
                bar.style.width = ((r.right - r.left) / box.width * 100) + "%";
                bar.style.height = ((r.bottom - r.top) / box.height * 100) + "%";
                return bar;
            }));
            page.append(paint);
            painted.push(paint);
        }
    }

    function catcherFor(layer) {
        let catcher = catchers.get(layer);
        if (catcher === undefined) {
            catcher = layer.querySelector(":scope > .endOfContent");
            if (catcher === null) {
                catcher = doc.createElement("div");
                catcher.className = "endOfContent";
                layer.append(catcher);
            }
            catchers.set(layer, catcher);
        }
        return catcher;
    }

    function release(layer) {
        layer.classList.remove("selecting");
        const catcher = catchers.get(layer);
        if (catcher !== undefined && catcher.parentNode !== layer) {
            layer.append(catcher);
        }
        if (catcher !== undefined) {
            catcher.style.width = "";
            catcher.style.height = "";
        }
    }

    function onChange() {
        const selection = doc.getSelection();
        if (selection === null || selection.rangeCount === 0 || selection.isCollapsed) {
            for (const layer of active) {
                release(layer);
            }
            active = new Set();
            previous = null;
            clearPaint();
            return;
        }

        const now = new Set();
        for (const layer of doc.querySelectorAll(".textLayer, .ocrLayer")) {
            if (selection.containsNode(layer, true)) {
                now.add(layer);
                layer.classList.add("selecting");
            }
        }
        for (const layer of active) {
            if (!now.has(layer)) {
                release(layer);
            }
        }
        active = now;
        if (now.size === 0) {
            clearPaint();
        }

        const range = selection.getRangeAt(0);
        const atStart = movesStart(range, previous);
        previous = range.cloneRange();
        if (now.size > 0) {
            paintRange(range);
        }

        const edge = edgeElement(range, atStart);
        const layer = edge?.parentElement?.closest(".textLayer, .ocrLayer");
        if (!layer || !now.has(layer)) {
            return;
        }
        const catcher = catcherFor(layer);
        catcher.style.width = layer.style.width;
        catcher.style.height = layer.style.height;
        catcher.style.userSelect = "text";
        edge.parentElement.insertBefore(catcher, atStart ? edge : edge.nextSibling);
    }

    if (typeof doc.addEventListener !== "function") {
        return () => {};
    }
    doc.addEventListener("selectionchange", onChange);
    return () => doc.removeEventListener("selectionchange", onChange);
}

const RIGHT_TO_LEFT = /[\p{Script=Arabic}\p{Script=Hebrew}]/u;

/**
 * The text of [selection] in reading order. The browser joins the selected text layer spans in the
 * order pdf.js made them; on pages drawn letter by letter (Arabic) that is screen order, reversed
 * and in shaped letter forms, so such text is put back together from where each span is drawn.
 */
export function selectedText(selection) {
    const plain = selection.toString();
    if (selection.rangeCount === 0 || !RIGHT_TO_LEFT.test(plain)) {
        return plain;
    }
    const range = selection.getRangeAt(0);
    let root = range.commonAncestorContainer;
    if (root.nodeType === TEXT_NODE) {
        root = root.parentElement;
    }
    const scope = root?.closest(".textLayer") ?? root;
    if (!scope) {
        return plain;
    }
    const spans = scope.querySelectorAll(scope.matches(".textLayer") ? "span" : ".textLayer span");
    const pieces = [];
    for (const span of spans) {
        if (span.children.length > 0 || !range.intersectsNode(span)) {
            continue;
        }
        // Only the selected part of the spans at the ends.
        let str = span.textContent;
        const text = span.firstChild;
        if (text?.nodeType === TEXT_NODE) {
            const end = range.endContainer === text ? range.endOffset : str.length;
            const start = range.startContainer === text ? range.startOffset : 0;
            str = str.slice(start, end);
        } else if (range.endContainer === span && range.endOffset === 0) {
            str = "";
        }
        pieces.push(spanPiece(span, str));
    }
    if (pieces.length === 0) {
        return plain;
    }
    return readingText(pieces).text.replace(/[ \t]+\n/g, "\n").replace(/ {2,}/g, " ").trim();
}
