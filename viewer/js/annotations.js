// Draws the user's highlights and handwriting over the page shown, takes S Pen input, and marks
// the sentence being read aloud. Data comes from and goes back to the app through `channel`.

import {
    HIGHLIGHT_COLORS,
    findSentencePieces,
    pdfRectToCss,
    selectionToPdfRects,
    strokeHits,
    thinPoints,
} from "./marks.js";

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

/**
 * @param {object} options
 * @param {HTMLCanvasElement} options.canvas the page picture
 * @param {(width: number, height: number, layer: HTMLElement) => void} options.place
 *        aligns a layer with the page picture
 * @param {() => HTMLElement} options.textLayer the current text layer
 */
export function createAnnotationLayers({ canvas, place, textLayer }) {
    const marksLayer = document.getElementById("marks");
    const inkCanvas = document.getElementById("ink");
    let pageNumber = 0;
    let viewport = null;
    let strokes = [];
    let highlights = [];
    const ink = { enabled: false, tool: "pen", color: "black" };
    let drawing = null;
    let panning = null;
    let lastMarkTap = null;

    function pageSize() {
        return {
            width: parseFloat(canvas.style.width) || canvas.clientWidth,
            height: parseFloat(canvas.style.height) || canvas.clientHeight,
        };
    }

    function pageOrigin() {
        const box = canvas.getBoundingClientRect();
        const cs = globalThis.getComputedStyle(canvas);
        return {
            left: box.left + (parseFloat(cs.paddingLeft) || 0),
            top: box.top + (parseFloat(cs.paddingTop) || 0),
        };
    }

    function readJson(text, fallback) {
        try {
            const value = JSON.parse(text);
            return value ?? fallback;
        } catch {
            return fallback;
        }
    }

    /** Shows the highlights and handwriting of page [number] drawn with [newViewport]. */
    function show(number, newViewport) {
        if (number !== pageNumber) {
            highlights = readJson(channel.getMarks(number), []);
            strokes = readJson(channel.getInk(number), []);
        }
        pageNumber = number;
        viewport = newViewport;
        layout();
    }

    /** Reloads the page's marks from the app, after it changed them. */
    function refresh() {
        if (pageNumber === 0) {
            return;
        }
        highlights = readJson(channel.getMarks(pageNumber), []);
        strokes = readJson(channel.getInk(pageNumber), []);
        layout();
    }

    function layout() {
        if (viewport === null) {
            return;
        }
        const { width, height } = pageSize();
        if (marksLayer) {
            marksLayer.style.width = width + "px";
            marksLayer.style.height = height + "px";
            place(width, height, marksLayer);
            drawHighlights();
            marksLayer.hidden = false;
        }
        if (inkCanvas) {
            const ratio = Math.min(globalThis.devicePixelRatio || 1, 4096 / Math.max(width, height, 1));
            inkCanvas.width = Math.round(width * ratio);
            inkCanvas.height = Math.round(height * ratio);
            inkCanvas.style.width = width + "px";
            inkCanvas.style.height = height + "px";
            place(width, height, inkCanvas);
            drawInk();
            inkCanvas.hidden = false;
        }
    }

    /** Hides the layers while the page is being zoomed with two fingers. */
    function hide() {
        if (marksLayer) {
            marksLayer.hidden = true;
        }
        if (inkCanvas) {
            inkCanvas.hidden = true;
        }
    }

    function reposition() {
        const { width, height } = pageSize();
        if (marksLayer) {
            place(width, height, marksLayer);
        }
        if (inkCanvas) {
            place(width, height, inkCanvas);
        }
    }

    function drawHighlights() {
        const toViewport = (rect) => [
            ...viewport.convertToViewportPoint(rect[0], rect[1]),
            ...viewport.convertToViewportPoint(rect[2], rect[3]),
        ];
        const children = [];
        for (const highlight of highlights) {
            const color = HIGHLIGHT_COLORS[highlight.color] || HIGHLIGHT_COLORS.yellow;
            for (const rect of highlight.rects) {
                const css = pdfRectToCss(rect, toViewport);
                const div = document.createElement("div");
                div.className = "mark";
                div.dataset.id = highlight.id;
                div.style.left = css.left + "px";
                div.style.top = css.top + "px";
                div.style.width = css.width + "px";
                div.style.height = css.height + "px";
                div.style.background = color;
                if (highlight.note) {
                    div.classList.add("noted");
                }
                children.push(div);
            }
        }
        marksLayer.replaceChildren(...children);
    }

    function strokeStyle(context, stroke, scale) {
        const highlighter = stroke.tool === "highlighter";
        context.globalCompositeOperation = highlighter ? "multiply" : "source-over";
        context.globalAlpha = highlighter ? 0.38 : 1;
        context.strokeStyle = INK_COLORS[stroke.color] || INK_COLORS.black;
        context.lineWidth = Math.max(1, (stroke.width || PEN_WIDTH) * scale);
        context.lineCap = highlighter ? "butt" : "round";
        context.lineJoin = "round";
    }

    function drawStroke(context, stroke, scale) {
        const points = stroke.points;
        if (points.length < 2) {
            return;
        }
        strokeStyle(context, stroke, scale);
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

    function drawInk() {
        const context = inkCanvas.getContext("2d");
        const ratio = inkCanvas.width / (parseFloat(inkCanvas.style.width) || 1);
        context.setTransform(ratio, 0, 0, ratio, 0, 0);
        context.clearRect(0, 0, inkCanvas.width, inkCanvas.height);
        for (const stroke of strokes) {
            drawStroke(context, stroke, viewport.scale);
        }
        if (drawing !== null) {
            drawStroke(context, drawing, viewport.scale);
        }
        context.globalAlpha = 1;
        context.globalCompositeOperation = "source-over";
    }

    function toPdfPoint(event) {
        const origin = pageOrigin();
        return viewport.convertToPdfPoint(event.clientX - origin.left, event.clientY - origin.top);
    }

    function saveInk() {
        channel.setInk(pageNumber, JSON.stringify(strokes));
    }

    function erase(point) {
        const before = strokes.length;
        strokes = strokes.filter((stroke) => !strokeHits(stroke.points, point[0], point[1], ERASER_RADIUS));
        if (strokes.length !== before) {
            drawInk();
            saveInk();
        }
    }

    // The S Pen writes; a finger scrolls the page as usual. The pen's side button erases.
    function onPointerDown(event) {
        if (!ink.enabled || viewport === null) {
            return;
        }
        if (event.pointerType !== "pen" && event.pointerType !== "mouse") {
            panning = { id: event.pointerId, x: event.clientX, y: event.clientY };
            return;
        }
        event.preventDefault();
        inkCanvas.setPointerCapture(event.pointerId);
        const point = toPdfPoint(event);
        const erasing = ink.tool === "eraser" || (event.buttons & 2) !== 0 || (event.buttons & 32) !== 0;
        if (erasing) {
            drawing = { erasing: true, id: event.pointerId };
            erase(point);
            return;
        }
        drawing = {
            id: event.pointerId,
            tool: ink.tool,
            color: ink.color,
            width: ink.tool === "highlighter" ? HIGHLIGHTER_WIDTH : PEN_WIDTH,
            points: [point[0], point[1]],
        };
        drawInk();
    }

    function onPointerMove(event) {
        if (panning !== null && event.pointerId === panning.id) {
            globalThis.scrollBy(panning.x - event.clientX, panning.y - event.clientY);
            panning.x = event.clientX;
            panning.y = event.clientY;
            return;
        }
        if (drawing === null || event.pointerId !== drawing.id) {
            return;
        }
        event.preventDefault();
        const events = event.getCoalescedEvents ? event.getCoalescedEvents() : [event];
        for (const e of events.length > 0 ? events : [event]) {
            const point = toPdfPoint(e);
            if (drawing.erasing) {
                erase(point);
            } else {
                drawing.points.push(point[0], point[1]);
            }
        }
        if (!drawing.erasing) {
            drawInk();
        }
    }

    function onPointerUp(event) {
        if (panning !== null && event.pointerId === panning.id) {
            panning = null;
            return;
        }
        if (drawing === null || event.pointerId !== drawing.id) {
            return;
        }
        const stroke = drawing;
        drawing = null;
        if (!stroke.erasing) {
            stroke.points = thinPoints(stroke.points, 0.35).map((v) => Math.round(v * 100) / 100);
            delete stroke.id;
            strokes.push(stroke);
            drawInk();
            saveInk();
        }
    }

    if (inkCanvas) {
        inkCanvas.addEventListener("pointerdown", onPointerDown);
        inkCanvas.addEventListener("pointermove", onPointerMove);
        inkCanvas.addEventListener("pointerup", onPointerUp);
        inkCanvas.addEventListener("pointercancel", onPointerUp);
    }

    // Remember a touch on a highlight; the app asks for it when it sees the tap.
    document.addEventListener?.("pointerdown", function (event) {
        if (!marksLayer || ink.enabled) {
            return;
        }
        for (const mark of marksLayer.children) {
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
        show,
        hide,
        refresh,
        reposition,

        /** Forgets the page shown, for a newly opened document. */
        reset() {
            pageNumber = 0;
            viewport = null;
            highlights = [];
            strokes = [];
        },

        setInkMode(options) {
            ink.enabled = Boolean(options.enabled);
            ink.tool = options.tool || "pen";
            ink.color = options.color || "black";
            if (inkCanvas) {
                inkCanvas.classList.toggle("active", ink.enabled);
            }
            if (!ink.enabled) {
                drawing = null;
                panning = null;
            }
        },

        undoInk() {
            if (strokes.length === 0) {
                return false;
            }
            strokes.pop();
            drawInk();
            saveInk();
            return true;
        },

        clearInk() {
            strokes = [];
            drawInk();
            saveInk();
        },

        /** The highlight a finger just touched, or "" if none. */
        takeMarkTap() {
            const tap = lastMarkTap;
            lastMarkTap = null;
            return tap !== null && Date.now() - tap.time < TAP_WINDOW_MS ? tap.id : "";
        },

        /** The selected text and where it is on the page, in PDF units. */
        selectionForHighlight() {
            const selection = globalThis.getSelection();
            if (viewport === null || selection.rangeCount === 0) {
                return null;
            }
            const text = selection.toString().trim();
            const range = selection.getRangeAt(0);
            const rects = selectionToPdfRects(
                Array.from(range.getClientRects()),
                pageOrigin(),
                (x, y) => viewport.convertToPdfPoint(x, y)
            );
            if (text === "" || rects.length === 0) {
                return null;
            }
            selection.removeAllRanges();
            return {
                page: pageNumber,
                text,
                rects: rects.map((r) => r.map((v) => Math.round(v * 100) / 100)),
            };
        },

        /** Marks the sentence being read aloud; an empty sentence clears the mark. */
        markSpoken(sentence) {
            const layer = textLayer();
            for (const span of layer.querySelectorAll("span.spoken")) {
                span.classList.remove("spoken");
            }
            if (!sentence) {
                return false;
            }
            const spans = Array.from(layer.querySelectorAll("span")).filter((s) => s.children.length === 0);
            const found = findSentencePieces(spans.map((s) => s.textContent), sentence);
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
