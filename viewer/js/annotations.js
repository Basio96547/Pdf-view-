// Draws the user's highlights and handwriting on every page on screen, takes S Pen input, and marks
// the sentence being read aloud. Data comes from and goes back to the app through `channel`.
//
// Each drawn page gets its own highlight layer and ink canvas. Both are laid out in fractions of
// the page, so they stretch with it while zooming and only the ink is redrawn sharper afterwards.

import {
    HIGHLIGHT_COLORS,
    createInkHistory,
    pdfRectToCss,
    selectionToPdfRects,
    strokeHits,
    thinPoints,
} from "./marks.js";
import { selectedText } from "./selection.js";
import { findSpokenPieces, spanPiece } from "./text.js";

const INK_COLORS = {
    black: "#1c1c1e",
    blue: "#0a5bd8",
    red: "#d70015",
    green: "#1e8e3e",
    yellow: "#ffd60a",
};

// Pen tip width in PDF units (1/72 inch) for each tool.
const PEN_WIDTH = 1.4;
const HIGHLIGHTER_WIDTH = 9;
const ERASER_RADIUS = 6;
// A finger touching a highlight within this time counts as a tap on it.
const TAP_WINDOW_MS = 700;
const MAX_INK_PIXELS_SIDE = 4096;

function readJson(text, fallback) {
    try {
        const value = JSON.parse(text);
        return value ?? fallback;
    } catch {
        return fallback;
    }
}

/**
 * @param {object} options
 * @param {() => number} options.currentPage the page undo and clear act on
 * @param {(page: number) => HTMLElement | null} options.textLayer the text layer of a page
 */
export function createAnnotationLayers({ currentPage, textLayer }) {
    /**
     * Drawn pages: number -> {element, viewport (scale 1), marksLayer, inkCanvas, highlights, strokes}.
     * @type {Map<number, object>}
     */
    const pages = new Map();
    const ink = { enabled: false, tool: "pen", color: "black" };
    let drawing = null;
    let panning = null;
    let lastMarkTap = null;
    const history = createInkHistory();

    function load(state) {
        state.highlights = readJson(channel.getMarks(state.number), []);
        state.strokes = readJson(channel.getInk(state.number), []);
    }

    /** Shows the highlights and handwriting of page [number], drawn in [element] with [viewport]. */
    function attach(number, element, viewport) {
        let state = pages.get(number);
        if (state === undefined || state.element !== element) {
            state?.marksLayer.remove();
            state?.inkCanvas.remove();
            state = { number, element, viewport, highlights: [], strokes: [] };
            state.marksLayer = document.createElement("div");
            state.marksLayer.className = "marksLayer";
            state.inkCanvas = document.createElement("canvas");
            state.inkCanvas.className = "inkLayer";
            state.inkCanvas.classList.toggle("active", ink.enabled);
            listen(state);
            element.append(state.marksLayer, state.inkCanvas);
            pages.set(number, state);
            load(state);
        }
        state.viewport = viewport;
        drawHighlights(state);
        sizeInk(state);
        drawInk(state);
    }

    /** Forgets a page that went far off screen. */
    function detach(number) {
        const state = pages.get(number);
        if (state !== undefined) {
            state.marksLayer.remove();
            state.inkCanvas.remove();
            pages.delete(number);
        }
    }

    function drawHighlights(state) {
        const { viewport } = state;
        const toViewport = (rect) => [
            ...viewport.convertToViewportPoint(rect[0], rect[1]),
            ...viewport.convertToViewportPoint(rect[2], rect[3]),
        ];
        const children = [];
        for (const highlight of state.highlights) {
            const color = HIGHLIGHT_COLORS[highlight.color] || HIGHLIGHT_COLORS.yellow;
            for (const rect of highlight.rects) {
                const css = pdfRectToCss(rect, toViewport);
                const div = document.createElement("div");
                div.className = "mark";
                div.dataset.id = highlight.id;
                div.style.left = (css.left / viewport.width * 100) + "%";
                div.style.top = (css.top / viewport.height * 100) + "%";
                div.style.width = (css.width / viewport.width * 100) + "%";
                div.style.height = (css.height / viewport.height * 100) + "%";
                div.style.background = color;
                if (highlight.note) {
                    div.classList.add("noted");
                }
                children.push(div);
            }
        }
        state.marksLayer.replaceChildren(...children);
    }

    /** Gives the ink canvas the pixel size of the page as now shown. */
    function sizeInk(state) {
        const width = state.element.clientWidth || state.viewport.width;
        const height = state.element.clientHeight || state.viewport.height;
        const ratio = Math.min(globalThis.devicePixelRatio || 1,
            MAX_INK_PIXELS_SIDE / Math.max(width, height, 1));
        state.inkCanvas.width = Math.max(1, Math.round(width * ratio));
        state.inkCanvas.height = Math.max(1, Math.round(height * ratio));
    }

    function strokeStyle(context, stroke, unit) {
        const highlighter = stroke.tool === "highlighter";
        context.globalCompositeOperation = highlighter ? "multiply" : "source-over";
        context.globalAlpha = highlighter ? 0.38 : 1;
        context.strokeStyle = INK_COLORS[stroke.color] || INK_COLORS.black;
        context.lineWidth = Math.max(unit, stroke.width || PEN_WIDTH);
        context.lineCap = highlighter ? "butt" : "round";
        context.lineJoin = "round";
    }

    function drawStroke(context, viewport, stroke, unit) {
        const points = stroke.points;
        if (points.length < 2) {
            return;
        }
        strokeStyle(context, stroke, unit);
        context.beginPath();
        const first = viewport.convertToViewportPoint(points[0], points[1]);
        context.moveTo(first[0], first[1]);
        if (points.length === 2) {
            context.lineTo(first[0] + 0.01, first[1]);
        }
        for (let i = 2; i < points.length; i += 2) {
            const p = viewport.convertToViewportPoint(points[i], points[i + 1]);
            context.lineTo(p[0], p[1]);
        }
        context.stroke();
    }

    function drawInk(state) {
        const canvas = state.inkCanvas;
        const context = canvas.getContext("2d");
        if (context === null) {
            return;
        }
        // Strokes are drawn in page units (the scale-1 viewport), scaled to the canvas pixels.
        const scale = canvas.width / state.viewport.width;
        context.setTransform(1, 0, 0, 1, 0, 0);
        context.clearRect(0, 0, canvas.width, canvas.height);
        context.setTransform(scale, 0, 0, scale, 0, 0);
        for (const stroke of state.strokes) {
            drawStroke(context, state.viewport, stroke, 1 / scale);
        }
        if (drawing !== null && drawing.page === state.number && !drawing.erasing) {
            drawStroke(context, state.viewport, drawing, 1 / scale);
        }
        context.globalAlpha = 1;
        context.globalCompositeOperation = "source-over";
    }

    function toPdfPoint(state, event) {
        const box = state.inkCanvas.getBoundingClientRect();
        const k = state.viewport.width / (box.width || 1);
        return state.viewport.convertToPdfPoint((event.clientX - box.left) * k, (event.clientY - box.top) * k);
    }

    function saveInk(state) {
        channel.setInk(state.number, JSON.stringify(state.strokes));
    }

    function erase(state, point) {
        const before = state.strokes;
        state.strokes = before.filter((stroke) => !strokeHits(stroke.points, point[0], point[1], ERASER_RADIUS));
        if (state.strokes.length !== before.length) {
            // One eraser gesture is one step to undo.
            if (!drawing.recorded) {
                history.record(state.number, before);
                drawing.recorded = true;
            }
            drawInk(state);
            saveInk(state);
        }
    }

    // The S Pen writes; a finger scrolls the page as usual. The pen's side button erases.
    function listen(state) {
        const canvas = state.inkCanvas;
        canvas.addEventListener("pointerdown", function (event) {
            if (!ink.enabled) {
                return;
            }
            if (event.pointerType !== "pen" && event.pointerType !== "mouse") {
                panning = { id: event.pointerId, x: event.clientX, y: event.clientY };
                return;
            }
            event.preventDefault();
            canvas.setPointerCapture(event.pointerId);
            const point = toPdfPoint(state, event);
            const erasing = ink.tool === "eraser" || (event.buttons & 2) !== 0 || (event.buttons & 32) !== 0;
            if (erasing) {
                drawing = { erasing: true, id: event.pointerId, page: state.number };
                erase(state, point);
                return;
            }
            drawing = {
                id: event.pointerId,
                page: state.number,
                tool: ink.tool,
                color: ink.color,
                width: ink.tool === "highlighter" ? HIGHLIGHTER_WIDTH : PEN_WIDTH,
                points: [point[0], point[1]],
            };
            drawInk(state);
        });

        canvas.addEventListener("pointermove", function (event) {
            if (panning !== null && event.pointerId === panning.id) {
                globalThis.scrollBy(panning.x - event.clientX, panning.y - event.clientY);
                panning.x = event.clientX;
                panning.y = event.clientY;
                return;
            }
            if (drawing === null || event.pointerId !== drawing.id || drawing.page !== state.number) {
                return;
            }
            event.preventDefault();
            const events = event.getCoalescedEvents ? event.getCoalescedEvents() : [event];
            for (const e of events.length > 0 ? events : [event]) {
                const point = toPdfPoint(state, e);
                if (drawing.erasing) {
                    erase(state, point);
                } else {
                    drawing.points.push(point[0], point[1]);
                }
            }
            if (!drawing.erasing) {
                drawInk(state);
            }
        });

        function onUp(event) {
            if (panning !== null && event.pointerId === panning.id) {
                panning = null;
                return;
            }
            if (drawing === null || event.pointerId !== drawing.id || drawing.page !== state.number) {
                return;
            }
            const stroke = drawing;
            drawing = null;
            if (!stroke.erasing) {
                stroke.points = thinPoints(stroke.points, 0.35).map((v) => Math.round(v * 100) / 100);
                delete stroke.id;
                delete stroke.page;
                history.record(state.number, state.strokes);
                state.strokes.push(stroke);
                drawInk(state);
                saveInk(state);
            }
        }
        canvas.addEventListener("pointerup", onUp);
        canvas.addEventListener("pointercancel", onUp);
    }

    // Remember a touch on a highlight; the app asks for it when it sees the tap.
    document.addEventListener?.("pointerdown", function (event) {
        if (ink.enabled) {
            return;
        }
        for (const mark of document.querySelectorAll(".marksLayer > .mark")) {
            const r = mark.getBoundingClientRect();
            if (event.clientX >= r.left && event.clientX <= r.right &&
                    event.clientY >= r.top && event.clientY <= r.bottom) {
                lastMarkTap = { id: mark.dataset.id, time: Date.now() };
                return;
            }
        }
        lastMarkTap = null;
    }, true);

    return {
        attach,
        detach,

        /** Reloads the marks of every drawn page from the app, after it changed them. */
        refresh() {
            for (const state of pages.values()) {
                load(state);
                drawHighlights(state);
                drawInk(state);
            }
        },

        /** Forgets every page, for a newly opened document or a new layout. */
        reset() {
            for (const number of [...pages.keys()]) {
                detach(number);
            }
            drawing = null;
            panning = null;
        },

        setInkMode(options) {
            ink.enabled = Boolean(options.enabled);
            ink.tool = options.tool || "pen";
            ink.color = options.color || "black";
            for (const state of pages.values()) {
                state.inkCanvas.classList.toggle("active", ink.enabled);
            }
            if (!ink.enabled) {
                drawing = null;
                panning = null;
            }
        },

        /** Forgets what can be undone, for another document. */
        clearHistory() {
            history.clear();
        },

        undoInk() {
            const change = history.take();
            if (change !== null) {
                const changed = pages.get(change.page);
                if (changed === undefined) {
                    channel.setInk(change.page, JSON.stringify(change.strokes));
                } else {
                    changed.strokes = change.strokes;
                    drawInk(changed);
                    saveInk(changed);
                }
                return true;
            }
            // Nothing drawn since the lecture opened: take strokes off the page on screen.
            const state = pages.get(currentPage());
            if (state === undefined || state.strokes.length === 0) {
                return false;
            }
            state.strokes.pop();
            drawInk(state);
            saveInk(state);
            return true;
        },

        clearInk() {
            const state = pages.get(currentPage());
            if (state === undefined) {
                return;
            }
            if (state.strokes.length === 0) {
                return;
            }
            history.record(state.number, state.strokes);
            state.strokes = [];
            drawInk(state);
            saveInk(state);
        },

        /** The highlight a finger just touched, or "" if none. */
        takeMarkTap() {
            const tap = lastMarkTap;
            lastMarkTap = null;
            return tap !== null && Date.now() - tap.time < TAP_WINDOW_MS ? tap.id : "";
        },

        /** The selected text and where it is on its page, in PDF units. */
        selectionForHighlight() {
            const selection = globalThis.getSelection();
            if (selection.rangeCount === 0) {
                return null;
            }
            const range = selection.getRangeAt(0);
            let node = range.startContainer;
            if (node.nodeType !== 1) {
                node = node.parentElement;
            }
            const pageElement = node?.closest(".page");
            const state = pageElement ? pages.get(Number(pageElement.dataset.page)) : undefined;
            if (state === undefined) {
                return null;
            }
            const text = selectedText(selection).trim();
            const box = state.element.getBoundingClientRect();
            const k = state.viewport.width / (box.width || 1);
            // A selection running onto the next page is marked on the page it starts on.
            const onPage = Array.from(range.getClientRects()).filter(function (r) {
                const middle = (r.top + r.bottom) / 2;
                return middle >= box.top && middle <= box.bottom;
            });
            const rects = selectionToPdfRects(onPage, box,
                (x, y) => state.viewport.convertToPdfPoint(x * k, y * k));
            if (text === "" || rects.length === 0) {
                return null;
            }
            selection.removeAllRanges();
            return {
                page: state.number,
                text,
                rects: rects.map((r) => r.map((v) => Math.round(v * 100) / 100)),
            };
        },

        /** Marks the sentence being read aloud; an empty sentence clears the mark. */
        markSpoken(sentence) {
            for (const span of document.querySelectorAll(".textLayer span.spoken")) {
                span.classList.remove("spoken");
            }
            const layer = textLayer(currentPage());
            if (!sentence || !layer) {
                return false;
            }
            const spans = Array.from(layer.querySelectorAll("span")).filter((s) => s.children.length === 0);
            // Placed as drawn, so that pages drawn letter by letter (Arabic) are read in order.
            const found = findSpokenPieces(spans.map((span) => spanPiece(span)), sentence);
            for (const index of found) {
                spans[index].classList.add("spoken");
            }
            if (found.length > 0) {
                const r = spans[found[0]].getBoundingClientRect();
                if (r.top < 80 || r.bottom > globalThis.innerHeight - 80) {
                    globalThis.scrollBy({ top: r.top - globalThis.innerHeight / 3, behavior: "smooth" });
                }
            }
            return found.length > 0;
        },
    };
}
