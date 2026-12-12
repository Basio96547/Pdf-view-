// Keeps a text selection on the page steady. The text layer is a pile of absolutely placed spans
// with gaps between them, and without a guard the browser jumps to the end of the page (or the
// start) as soon as a handle is dragged over a gap. The usual cure, as in the pdf.js viewer, is a
// "selecting" layer: an invisible block that sits next to the selection edge and catches the
// pointer in the gaps, so the selection stays on the nearest text.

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
 * Starts guarding selections made in text layers.
 * @param {Document} doc
 * @returns {() => void} stops guarding
 */
export function guardSelection(doc) {
    /** @type {WeakMap<Element, HTMLElement>} */
    const catchers = new WeakMap();
    let active = new Set();
    let previous = null;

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

        const range = selection.getRangeAt(0);
        const atStart = movesStart(range, previous);
        previous = range.cloneRange();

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
