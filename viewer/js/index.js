import "./polyfill.js";
import {
    GlobalWorkerOptions,
    PasswordResponses,
    TextLayer,
    getDocument,
} from "pdfjs-dist";
import { getSimplifiedOutline } from "./outline.js";
import { applyReadingMode, fitPaper, soakPicture } from "./paper.js";
import { joinTextItems } from "./ai.js";
import { rememberSpanPieces } from "./text.js";
import { dropCoveredLines, fillOcrLayer, parseOcrLines } from "./ocr.js";
import { arrangeRightToLeftLines } from "./textlayer.js";
import { typicalXHeight } from "./textsize.js";
import { contentBounds, cropViewBox } from "./trim.js";
import { createAnnotationLayers } from "./annotations.js";
import { saveWithNotes } from "./export.js";
import { guardSelection, selectedText } from "./selection.js";
import { anchoredScroll, isFar, mostVisible, renderOrder, visibleRange, zoomTransform } from "./pages.js";

GlobalWorkerOptions.workerSrc = "/viewer/js/worker.js";

// The document is one column of pages scrolled up and down. Every page has a slot of its final
// size from the start, so the scroll bar and the page positions are right; only the pages on
// screen (and one beyond each edge) are drawn, each with its own text layer, highlights and ink.

let pdfDoc = null;
let outlineAbort = new AbortController();
// Set while pdf.js waits for a password; calling it retries the same loading task.
let passwordCallback = null;
const pagesDiv = document.getElementById("pages");
const ocrLayer = document.getElementById("ocr");

/**
 * One per page, index = page number - 1.
 * unit: page size in CSS pixels at zoom 1 (rotated and trimmed), or null until known.
 * xHeight: typical height of its small letters in the same pixels, 0 until known or without text.
 * @type {Array<{number: number, element: HTMLElement, unit: {width: number, height: number} | null,
 *   canvas: HTMLCanvasElement | null, canvasKey: string, text: HTMLElement | null, textKey: string,
 *   xHeight: number}>}
 */
let slots = [];
let zoomRatio = 1;
let orientationDegrees = 0;
let currentPage = 1;
// The page last told to the app; a page asked for by the app that differs from it is a jump.
let reportedPage = 0;
// Scroll position we set ourselves; while it holds, the current page is the one we jumped to.
let pinnedScrollY = null;
let pinching = false;
let userZoomed = false;
// The first page of the document has been drawn; its print is soaking into the paper meanwhile.
let firstDrawn = false;
let soaking = false;
// Bumped for each document and each change that makes drawn pages stale.
let generation = 0;
let renderToken = null;
let measureGeneration = 0;
let updateQueued = false;

// OCR lines per "page:orientation", and the page each pending OCR request was made for.
const ocrResults = new Map();
const ocrRequests = new Map();
let measureContext = null;

// Trimming of white page margins: page number -> trimmed view box, or null for the full page.
let trimMargins = false;
const cropBoxes = new Map();
// Longest side, in pixels, of the small rendering used to find the printed area.
const TRIM_SAMPLE_SIDE = 400;

let isTextLayerVisible = false;

const annotations = createAnnotationLayers({
    currentPage: () => currentPage,
    textLayer: (number) => slots[number - 1]?.text ?? null,
});

function canvasKey() {
    return zoomRatio + "|" + orientationDegrees + "|" + trimMargins;
}

// Text layers follow the zoom through the --scale-factor variable; only turning or trimming the
// page makes them stale.
function textKey() {
    return orientationDegrees + "|" + trimMargins;
}

function insets() {
    const ratio = globalThis.devicePixelRatio || 1;
    return {
        left: channel.getInsetLeft() / ratio,
        top: channel.getInsetTop() / ratio,
        right: channel.getInsetRight() / ratio,
        bottom: channel.getInsetBottom() / ratio,
    };
}

/** The middle of the top bar, in CSS pixels: where paper soaks in from unless told otherwise. */
function topBar() {
    return { x: globalThis.innerWidth / 2, y: insets().top / 2 };
}

/** Viewport of the page, trimmed to its printed area when margin trimming is on. */
function pageViewport(page, scale, rotation) {
    const box = trimMargins ? cropBoxes.get(page.pageNumber) : null;
    if (!box) {
        return page.getViewport({ scale, rotation });
    }
    const PageViewport = page.getViewport({ scale: 1, rotation: 0 }).constructor;
    return new PageViewport({ viewBox: box, userUnit: page.userUnit || 1, scale, rotation });
}

function totalRotation(page) {
    return (orientationDegrees + page.rotate) % 360;
}

function unitOf(page) {
    const viewport = pageViewport(page, 1, totalRotation(page));
    return { width: viewport.width, height: viewport.height };
}

/** Works out the printed area of the page once, from a small rendering, when trimming is on. */
function ensureCropBox(page) {
    if (!trimMargins || cropBoxes.has(page.pageNumber)) {
        return Promise.resolve(page);
    }
    const base = page.getViewport({ scale: 1, rotation: 0 });
    const viewport = page.getViewport({
        scale: TRIM_SAMPLE_SIDE / Math.max(base.width, base.height),
        rotation: 0
    });
    const sample = document.createElement("canvas");
    sample.width = Math.max(1, Math.floor(viewport.width));
    sample.height = Math.max(1, Math.floor(viewport.height));
    const context = sample.getContext("2d", { alpha: false, willReadFrequently: true });
    context.fillStyle = "#fff";
    context.fillRect(0, 0, sample.width, sample.height);
    return page.render({ canvasContext: context, viewport }).promise.then(function () {
        const image = context.getImageData(0, 0, sample.width, sample.height);
        const pixelsPerUnit = sample.width / (page.view[2] - page.view[0]);
        const bounds = contentBounds(image.data, sample.width, sample.height);
        cropBoxes.set(page.pageNumber, cropViewBox(page.view, bounds, pixelsPerUnit));
        return page;
    }).catch(function (error) {
        console.log("trim error: " + error);
        cropBoxes.set(page.pageNumber, null);
        return page;
    });
}

/** Zoom that fits the page to the screen width, within the allowed range. */
function getDefaultZoomRatio(page) {
    return fitWidth(unitOf(page));
}

function fitWidth(unit) {
    const inset = insets();
    const width = Math.max(1, document.documentElement.clientWidth - inset.left - inset.right);
    return Math.max(Math.min(width / unit.width, channel.getMaxZoomRatio()), channel.getMinZoomRatio());
}

// --- Layout ---

function pageTop(number) {
    return slots[number - 1].element.offsetTop;
}

function pageBottom(number) {
    const element = slots[number - 1].element;
    return element.offsetTop + element.offsetHeight;
}

function estimatedUnit() {
    const known = slots[currentPage - 1]?.unit ?? slots.find((slot) => slot.unit !== null)?.unit;
    return known ?? { width: 612, height: 792 };
}

function sizeSlot(slot, estimate) {
    const unit = slot.unit ?? estimate;
    slot.element.style.width = (unit.width * zoomRatio) + "px";
    slot.element.style.height = (unit.height * zoomRatio) + "px";
}

function layoutAll() {
    pagesDiv.style.setProperty("--scale-factor", String(zoomRatio));
    const estimate = estimatedUnit();
    for (const slot of slots) {
        sizeSlot(slot, estimate);
    }
}

/**
 * Sets the real size of a page. A page above the screen that grows or shrinks would push the
 * pages being read; the scroll position moves with it so they stay put.
 */
function setUnit(slot, unit) {
    const old = slot.unit;
    if (old !== null && Math.abs(old.width - unit.width) < 0.01 && Math.abs(old.height - unit.height) < 0.01) {
        return;
    }
    const wasEstimate = old === null;
    const oldHeight = slot.element.offsetHeight;
    const above = slot.element.offsetTop + oldHeight <= globalThis.scrollY;
    slot.unit = unit;
    sizeSlot(slot, unit);
    if (above) {
        const delta = slot.element.offsetHeight - oldHeight;
        if (delta !== 0) {
            const pinned = pinnedScrollY === globalThis.scrollY;
            globalThis.scrollBy(0, delta);
            if (pinned) {
                pinnedScrollY = globalThis.scrollY;
            }
        }
    }
    // Pages not measured yet take the size of the first one known.
    if (wasEstimate && slots.every((other) => other === slot || other.unit === null)) {
        for (const other of slots) {
            if (other !== slot) {
                sizeSlot(other, unit);
            }
        }
    }
}

/** Learns the size of every page in the background, so the column has its real length. */
async function measurePages() {
    const token = ++measureGeneration;
    for (const slot of slots) {
        if (slot.unit !== null) {
            continue;
        }
        try {
            const page = await pdfDoc.getPage(slot.number);
            if (token !== measureGeneration) {
                return;
            }
            if (slot.unit === null) {
                setUnit(slot, unitOf(page));
            }
        } catch (error) {
            console.log("measure error: " + error);
        }
    }
    queueUpdate();
}

function buildSlots(count) {
    slots = [];
    const elements = [];
    for (let number = 1; number <= count; number++) {
        const element = document.createElement("div");
        element.className = "page";
        element.dataset.page = String(number);
        elements.push(element);
        slots.push({
            number, element, unit: null, canvas: null, canvasKey: "", text: null, textKey: "", xHeight: 0
        });
    }
    pagesDiv.replaceChildren(...elements);
}

function applyInsets() {
    const inset = insets();
    pagesDiv.style.paddingLeft = inset.left + "px";
    pagesDiv.style.paddingTop = inset.top + "px";
    pagesDiv.style.paddingRight = inset.right + "px";
    pagesDiv.style.paddingBottom = inset.bottom + "px";
    return inset;
}

/** Scrolls so the top of page [number] is just below the top bar. */
function scrollToPage(number) {
    const slot = slots[number - 1];
    if (slot === undefined) {
        return;
    }
    const inset = insets();
    globalThis.scrollTo(globalThis.scrollX, Math.max(0, slot.element.offsetTop - inset.top));
    pinnedScrollY = globalThis.scrollY;
    setCurrent(number);
    queueUpdate();
}

/** The point of a page under the screen point (x, y), as fractions of that page. */
function anchorAt(x, y) {
    if (slots.length === 0) {
        return null;
    }
    const docY = globalThis.scrollY + y;
    const range = visibleRange(slots.length, pageTop, pageBottom, docY, docY + 1);
    // In the gap between two pages, hold on to the page below.
    const number = range?.first ?? Math.min(slots.length, currentPage);
    const element = slots[number - 1].element;
    const box = element.getBoundingClientRect();
    return {
        number,
        rx: (x - box.left) / (box.width || 1),
        ry: (y - box.top) / (box.height || 1),
    };
}

/**
 * Changes the zoom, keeping the page point under (focusX, focusY) where it is on screen, or moving
 * the given [anchor] point of a page there.
 */
function applyZoom(newZoom, focusX, focusY, anchor = anchorAt(focusX, focusY)) {
    zoomRatio = newZoom;
    layoutAll();
    if (anchor !== null) {
        const box = slots[anchor.number - 1].element.getBoundingClientRect();
        const target = anchoredScroll(anchor, {
            left: box.left + globalThis.scrollX,
            top: box.top + globalThis.scrollY,
            width: box.width,
            height: box.height,
        }, focusX, focusY);
        globalThis.scrollTo(Math.max(0, target.x), Math.max(0, target.y));
    }
    pinnedScrollY = null;
}

// --- Two-finger zoom ---

// While two fingers zoom, the column of pages is only scaled on screen with a transform, which the
// GPU does each frame without laying anything out. Laying out every page and text layer at the new
// size for each finger movement took longer than a frame, so the zoom fell behind the fingers.
// The real layout happens once, when the fingers lift. [pinch] holds the transform meanwhile.
let pinch = null;

/** Scales the pages on screen to [newZoom], keeping the point under (focusX, focusY) in place. */
function pinchTo(newZoom, focusX, focusY) {
    if (pinch === null) {
        pinch = { zoom: zoomRatio, scale: 1, tx: 0, ty: 0 };
        pagesDiv.style.transformOrigin = "0 0";
        pagesDiv.style.willChange = "transform";
    }
    const shown = pinch.zoom * pinch.scale;
    // The focus in the column's own coordinates, as laid out before the transform.
    const qx = focusX + globalThis.scrollX - pagesDiv.offsetLeft;
    const qy = focusY + globalThis.scrollY - pagesDiv.offsetTop;
    const next = zoomTransform(pinch, newZoom / shown, qx, qy);
    pinch.scale = next.scale;
    pinch.tx = next.tx;
    pinch.ty = next.ty;
    pagesDiv.style.transform = `translate(${pinch.tx}px, ${pinch.ty}px) scale(${pinch.scale})`;
}

/** Drops the on-screen scaling of a two-finger zoom. */
function clearPinch() {
    pinch = null;
    pagesDiv.style.removeProperty("transform");
    pagesDiv.style.removeProperty("transform-origin");
    pagesDiv.style.removeProperty("will-change");
}

/**
 * The fingers lifted: lays the pages out at [newZoom] so that the page point now under
 * (focusX, focusY) stays there.
 */
function finishPinch(newZoom, focusX, focusY) {
    let anchor = null;
    if (pinch !== null && slots.length > 0) {
        // Which page is under the fingers, found in the layout without the transform.
        const qy = focusY + globalThis.scrollY - pagesDiv.offsetTop;
        const docY = pagesDiv.offsetTop + (qy - pinch.ty) / pinch.scale;
        const range = visibleRange(slots.length, pageTop, pageBottom, docY, docY + 1);
        const number = range?.first ?? Math.min(slots.length, currentPage);
        // Where on that page, from what is on screen now, transform included.
        const box = slots[number - 1].element.getBoundingClientRect();
        anchor = {
            number,
            rx: (focusX - box.left) / (box.width || 1),
            ry: (focusY - box.top) / (box.height || 1),
        };
    }
    clearPinch();
    if (newZoom > 0 && (newZoom !== zoomRatio || anchor !== null)) {
        applyZoom(newZoom, focusX, focusY, anchor ?? anchorAt(focusX, focusY));
    }
}

// --- Drawing ---

function setCurrent(number) {
    if (number !== currentPage || ocrLayer.parentElement !== slots[number - 1]?.element) {
        currentPage = number;
        updateOcrLayer();
    }
    if (number !== reportedPage) {
        reportedPage = number;
        channel.onPageScrolled?.(number);
    }
}

function queueUpdate() {
    if (!updateQueued) {
        updateQueued = true;
        globalThis.requestAnimationFrame(function () {
            updateQueued = false;
            update();
        });
    }
}

function dropDrawing(slot) {
    if (slot.canvas !== null) {
        slot.canvas.width = 0;
        slot.canvas.height = 0;
        slot.canvas.remove();
        slot.canvas = null;
        slot.canvasKey = "";
    }
    if (slot.text !== null) {
        slot.text.remove();
        slot.text = null;
        slot.textKey = "";
    }
    annotations.detach(slot.number);
}

/** Works out the page on screen, draws what is missing and drops what is far away. */
function update() {
    if (pdfDoc === null || slots.length === 0) {
        return;
    }
    const viewTop = globalThis.scrollY;
    const viewBottom = viewTop + globalThis.innerHeight;
    const range = visibleRange(slots.length, pageTop, pageBottom, viewTop, viewBottom) ??
        { first: currentPage, last: currentPage };
    if (pinnedScrollY !== globalThis.scrollY) {
        pinnedScrollY = null;
        const atEnd = viewBottom >= document.documentElement.scrollHeight - 2 && viewTop > 0;
        setCurrent(mostVisible(range, pageTop, pageBottom, viewTop, viewBottom, atEnd));
    }
    if (pinching) {
        return;
    }
    for (const slot of slots) {
        if ((slot.canvas !== null || slot.text !== null) && isFar(slot.number, range)) {
            dropDrawing(slot);
        }
    }
    // Drawing the next pages would make the short soak of the first one stutter.
    if (renderToken !== null || soaking) {
        return;
    }
    const wantedCanvas = canvasKey();
    const wantedText = textKey();
    for (const number of renderOrder(range, currentPage, slots.length)) {
        const slot = slots[number - 1];
        if (slot.canvasKey !== wantedCanvas || slot.textKey !== wantedText) {
            renderSlot(slot);
            return;
        }
    }
}

function handleRenderingError(error) {
    console.log("rendering error: " + error);
}

/** Draws one page: its picture, its text layer, its highlights and ink. One page at a time. */
async function renderSlot(slot) {
    const token = {};
    renderToken = token;
    const startGeneration = generation;
    const wantedCanvas = canvasKey();
    const wantedText = textKey();
    const stale = () => token !== renderToken || startGeneration !== generation;
    try {
        const page = await ensureCropBox(await pdfDoc.getPage(slot.number));
        if (stale()) {
            return;
        }
        setUnit(slot, unitOf(page));
        const rotation = totalRotation(page);
        const viewport = pageViewport(page, zoomRatio, rotation);

        if (slot.canvasKey !== wantedCanvas) {
            const ratio = globalThis.devicePixelRatio || 1;
            let drawViewport = viewport;
            const pixels = viewport.width * viewport.height * ratio * ratio;
            const maxPixels = channel.getMaxRenderPixels();
            if (pixels > maxPixels) {
                drawViewport = pageViewport(page, zoomRatio * Math.sqrt(maxPixels / pixels), rotation);
            }
            const canvas = document.createElement("canvas");
            canvas.width = Math.max(1, Math.floor(drawViewport.width * ratio));
            canvas.height = Math.max(1, Math.floor(drawViewport.height * ratio));
            const context = canvas.getContext("2d", { alpha: false });
            context.scale(ratio, ratio);
            await page.render({ canvasContext: context, viewport: drawViewport }).promise;
            if (stale() || wantedCanvas !== canvasKey()) {
                canvas.width = 0;
                canvas.height = 0;
                return;
            }
            if (slot.canvas !== null) {
                slot.canvas.width = 0;
                slot.canvas.height = 0;
                slot.canvas.replaceWith(canvas);
            } else {
                slot.element.prepend(canvas);
            }
            slot.canvas = canvas;
            slot.canvasKey = wantedCanvas;
            if (!firstDrawn) {
                firstDrawn = true;
                soaking = true;
                soakPicture(canvas, topBar(), function () {
                    soaking = false;
                    queueUpdate();
                });
            }
        }

        if (slot.textKey !== wantedText) {
            const div = document.createElement("div");
            div.className = "textLayer";
            const textContent = await page.getTextContent();
            const textViewport = pageViewport(page, zoomRatio, rotation);
            const textLayer = new TextLayer({
                textContentSource: textContent,
                container: div,
                viewport: textViewport,
            });
            await textLayer.render();
            // Where each span is on the page, to put the selected and the spoken text in order.
            rememberSpanPieces(textLayer.textDivs, textContent.items);
            arrangeRightToLeftLines(textLayer.textDivs, textContent.items, textViewport.rawDims,
                (text, family) => measureText(text, 100, family) / 100);
            slot.xHeight = typicalXHeight(textContent.items) * (page.userUnit || 1);
            if (stale() || wantedText !== textKey()) {
                return;
            }
            if (slot.text !== null) {
                slot.text.replaceWith(div);
            } else {
                slot.element.append(div);
            }
            slot.text = div;
            slot.textKey = wantedText;
        }

        annotations.attach(slot.number, slot.element, pageViewport(page, 1, rotation));
        if (slot.number === currentPage) {
            updateOcrLayer();
        }
    } catch (error) {
        handleRenderingError(error);
    } finally {
        if (token === renderToken) {
            renderToken = null;
            queueUpdate();
        }
    }
}

/** Throws away every drawn page (zoom, turn or trim changed in a way the pictures can't follow). */
function invalidateAll() {
    generation++;
    renderToken = null;
}

// --- App interface ---

globalThis.onRenderPage = function (zoom) {
    if (pdfDoc === null || slots.length === 0) {
        return;
    }
    const ratio = globalThis.devicePixelRatio || 1;
    if (zoom === 2) {
        // Two-finger zoom in progress: stretch the pages we have, keeping the point between the
        // fingers in place; draw sharp pages when the fingers lift.
        userZoomed = true;
        pinching = true;
        ocrLayer.hidden = true;
        const newZoom = channel.getZoomRatio();
        if (newZoom > 0) {
            pinchTo(newZoom, channel.getZoomFocusX() / ratio, channel.getZoomFocusY() / ratio);
        }
        return;
    }
    if (zoom === 1) {
        userZoomed = true;
        const wasPinching = pinching;
        pinching = false;
        const newZoom = channel.getZoomRatio();
        if (wasPinching) {
            finishPinch(newZoom, channel.getZoomFocusX() / ratio, channel.getZoomFocusY() / ratio);
        } else if (newZoom > 0 && newZoom !== zoomRatio) {
            applyZoom(newZoom, globalThis.innerWidth / 2, globalThis.innerHeight / 2);
        }
        updateOcrLayer();
        queueUpdate();
        return;
    }

    // A jump to another page, a turned document or a new zoom from the app.
    pinching = false;
    clearPinch();
    const target = channel.getPage();
    let changed = false;
    const degrees = channel.getDocumentOrientationDegrees();
    if (degrees !== orientationDegrees) {
        const swap = ((degrees - orientationDegrees + 360) / 90) % 2 === 1;
        orientationDegrees = degrees;
        if (swap) {
            for (const slot of slots) {
                if (slot.unit !== null) {
                    slot.unit = { width: slot.unit.height, height: slot.unit.width };
                }
            }
        }
        invalidateAll();
        changed = true;
        const unit = slots[currentPage - 1].unit;
        if (!userZoomed && unit !== null) {
            // A turned page has another width: fit it to the screen again.
            channel.setZoomRatio(fitWidth(unit));
        }
    }
    const newZoom = channel.getZoomRatio();
    if (newZoom > 0 && newZoom !== zoomRatio) {
        zoomRatio = newZoom;
        changed = true;
    }
    if (changed) {
        layoutAll();
    }
    if (target !== reportedPage || changed) {
        scrollToPage(target !== reportedPage ? target : currentPage);
    }
    queueUpdate();
};

guardSelection(document);

globalThis.addEventListener?.("scroll", queueUpdate, { passive: true });

globalThis.isTextSelected = function () {
    return globalThis.getSelection().toString() !== "";
};

globalThis.getDocumentOutline = function () {
    // Taken now: an abort that comes before getOutline() finishes must still stop this request.
    const abort = outlineAbort;
    const giveUp = function (error) {
        console.log("outline error: " + error);
        // Without an answer the outline would show as loading for ever.
        if (!abort.signal.aborted) {
            channel.setDocumentOutline(null);
        }
    };
    pdfDoc.getOutline().then(function(outline) {
        if (abort.signal.aborted) {
            return;
        }
        getSimplifiedOutline(outline, abort, pdfDoc).then(function(outlineEntries) {
            if (abort.signal.aborted) {
                return;
            }
            if (outlineEntries !== null) {
                channel.setDocumentOutline(JSON.stringify(outlineEntries));
            } else {
                channel.setDocumentOutline(null);
            }
        }).catch(giveUp);
    }).catch(giveUp);
};

globalThis.abortDocumentOutline = function () {
    outlineAbort.abort();
    outlineAbort = new AbortController();
};

globalThis.toggleTextLayerVisibility = function () {
    let textLayerForeground = "red";
    if (isTextLayerVisible) {
        textLayerForeground = "transparent";
    }
    document.documentElement.style.setProperty("--text-layer-foreground", textLayerForeground);
    isTextLayerVisible = !isTextLayerVisible;
};

globalThis.getSelectedText = function () {
    return selectedText(globalThis.getSelection());
};

globalThis.requestPageText = function (requestId) {
    pdfDoc.getPage(currentPage).then(function (page) {
        return page.getTextContent();
    }).then(function (content) {
        channel.onPageText(requestId, joinTextItems(content.items));
    }).catch(function (error) {
        console.log("requestPageText error: " + error);
        channel.onPageText(requestId, "");
    });
};

globalThis.requestDocumentText = async function (requestId, maxChars) {
    try {
        const parts = [];
        let length = 0;
        for (let number = 1; number <= pdfDoc.numPages && length < maxChars; number++) {
            const page = await pdfDoc.getPage(number);
            const text = joinTextItems((await page.getTextContent()).items);
            if (slots[number - 1]?.canvas == null) {
                page.cleanup();
            }
            if (text) {
                parts.push(text);
                length += text.length + 2;
            }
        }
        channel.onPageText(requestId, parts.join("\n\n").substring(0, maxChars));
    } catch (error) {
        console.log("requestDocumentText error: " + error);
        channel.onPageText(requestId, "");
    }
};

function measureText(text, fontSize, family = "sans-serif") {
    if (measureContext === null) {
        measureContext = document.createElement("canvas").getContext("2d");
    }
    measureContext.font = fontSize + "px " + family;
    return measureContext.measureText(text).width;
}

/** Shows the recognized text of the current page, if there is any, laid over the page. */
function updateOcrLayer() {
    const slot = slots[currentPage - 1];
    const lines = ocrResults.get(currentPage + ":" + orientationDegrees);
    if (slot === undefined || lines === undefined || lines.length === 0) {
        ocrLayer.replaceChildren();
        ocrLayer.hidden = true;
        return;
    }
    if (ocrLayer.parentElement !== slot.element) {
        slot.element.append(ocrLayer);
    }
    const width = slot.element.clientWidth;
    const height = slot.element.clientHeight;
    fillOcrLayer(ocrLayer, lines, width, height, measureText);
    ocrLayer.hidden = false;
}

/** Boxes of the PDF's own text of a page on screen, as fractions of the page. */
function existingTextRects(number) {
    const slot = slots[number - 1];
    if (slot === undefined || slot.text === null) {
        return [];
    }
    const box = slot.element.getBoundingClientRect();
    if (box.width <= 0 || box.height <= 0) {
        return [];
    }
    const rects = [];
    for (const span of slot.text.querySelectorAll("span")) {
        if (span.textContent.trim() === "") {
            continue;
        }
        const r = span.getBoundingClientRect();
        rects.push({
            left: (r.left - box.left) / box.width,
            top: (r.top - box.top) / box.height,
            right: (r.right - box.left) / box.width,
            bottom: (r.bottom - box.top) / box.height,
        });
    }
    return rects;
}

/** A JPEG of the page (as shown: turned and trimmed) whose longest side is [maxSide] pixels. */
async function pageImageBase64(number, maxSide) {
    const page = await ensureCropBox(await pdfDoc.getPage(number));
    const rotation = totalRotation(page);
    const unit = pageViewport(page, 1, rotation);
    const viewport = pageViewport(page, maxSide / Math.max(unit.width, unit.height), rotation);
    const canvas = document.createElement("canvas");
    canvas.width = Math.max(1, Math.round(viewport.width));
    canvas.height = Math.max(1, Math.round(viewport.height));
    const context = canvas.getContext("2d", { alpha: false });
    context.fillStyle = "#ffffff";
    context.fillRect(0, 0, canvas.width, canvas.height);
    await page.render({ canvasContext: context, viewport }).promise;
    const dataUrl = canvas.toDataURL("image/jpeg", 0.9);
    canvas.width = 0;
    canvas.height = 0;
    return dataUrl.substring(dataUrl.indexOf(",") + 1);
}

/** Sends a picture of the page for OCR; the result comes back through applyOcrResult. */
globalThis.requestOcrImage = function (requestId, maxSide) {
    const number = currentPage;
    ocrRequests.set(requestId, { page: number, orientation: orientationDegrees });
    pageImageBase64(number, maxSide).then(function (image) {
        channel.onPageImage(requestId, image);
    }).catch(function (error) {
        console.log("requestOcrImage error: " + error);
        channel.onPageImage(requestId, "");
    });
};

/** Lays the recognized lines over the page. Returns how many lines were added. */
globalThis.applyOcrResult = function (requestId, value) {
    const request = ocrRequests.get(requestId);
    ocrRequests.delete(requestId);
    if (request === undefined) {
        return 0;
    }
    const sameTurn = request.orientation === orientationDegrees;
    const lines = dropCoveredLines(parseOcrLines(value), sameTurn ? existingTextRects(request.page) : []);
    ocrResults.set(request.page + ":" + request.orientation, lines);
    if (sameTurn && request.page === currentPage) {
        updateOcrLayer();
    }
    return lines.length;
};

globalThis.requestPageImage = function (requestId, maxSide) {
    pageImageBase64(currentPage, maxSide).then(function (image) {
        channel.onPageImage(requestId, image);
    }).catch(function (error) {
        console.log("requestPageImage error: " + error);
        channel.onPageImage(requestId, "");
    });
};

/**
 * Shows the pages in reading mode [mode] with paper texture [texture] (see paper.js). A new mode
 * soaks in from (x, y), a point of the screen in screen pixels, or from the top bar without one.
 */
globalThis.setReadingMode = function (mode, texture, x, y) {
    const ratio = globalThis.devicePixelRatio || 1;
    const origin = Number.isFinite(x) && Number.isFinite(y) ? { x: x / ratio, y: y / ratio } : topBar();
    applyReadingMode(mode, texture, origin);
};

/**
 * Typical height of the small letters of the current page at zoom 1, in CSS pixels (dp on Android).
 * 0 when the page has no text of its own, such as a scan.
 */
globalThis.pageXHeight = function () {
    return slots[currentPage - 1]?.xHeight ?? 0;
};

globalThis.loadDocument = function () {
    if (passwordCallback !== null) {
        // A password was asked for: give it to the same loading task instead of starting a new
        // one (each new task starts another worker holding the whole file).
        const retry = passwordCallback;
        passwordCallback = null;
        retry(channel.getPassword());
        return;
    }
    userZoomed = false;
    applyReadingMode(channel.getReadingMode(), channel.getPaperTexture());
    const pdfPassword = channel.getPassword();
    const loadingTask = getDocument({
        url: "https://localhost/placeholder.pdf",
        cMapUrl: "https://localhost/viewer/cmaps/",
        cMapPacked: true,
        password: pdfPassword,
        iccUrl: "https://localhost/viewer/iccs/",
        // This flag controls jpx/icc and PostScript Calculator function compiler at the same time.
        // See https://github.com/GrapheneOS/PdfViewer/issues/634#issuecomment-4356820142
        // for security justifications.
        //
        // Note that CSP is only applied to index.html, not workers where WASM runs
        useWasm: true,
        // If a font isn't embedded, the viewer falls back to default system fonts. On Android,
        // there often isn't a good substitution provided by the OS, so we need to bundle standard
        // fonts to improve the rendering of certain PDFs:
        //
        // https://github.com/mozilla/pdf.js/pull/18465
        // https://bugzilla.mozilla.org/show_bug.cgi?id=1882613
        useSystemFonts: false,
        standardFontDataUrl: "https://localhost/viewer/standard_fonts/",
        wasmUrl: "https://localhost/viewer/wasm/"
    });
    loadingTask.onPassword = (updatePassword, error) => {
        passwordCallback = updatePassword;
        if (error === PasswordResponses.NEED_PASSWORD) {
            channel.showPasswordPrompt();
        } else if (error === PasswordResponses.INCORRECT_PASSWORD) {
            channel.invalidPassword();
        }
    };

    loadingTask.promise.then(async function (newDoc) {
        channel.onLoaded();
        pdfDoc = newDoc;
        invalidateAll();
        cropBoxes.clear();
        ocrResults.clear();
        annotations.reset();
        annotations.clearHistory();
        trimMargins = channel.getTrimMargins();
        orientationDegrees = channel.getDocumentOrientationDegrees();
        channel.setNumPages(pdfDoc.numPages);
        pdfDoc.getMetadata().then(function (data) {
            channel.setDocumentProperties(JSON.stringify(data.info));
        }).catch(function (error) {
            console.log("getMetadata error: " + error);
        });
        pdfDoc.getOutline().then(function(outline) {
            channel.setHasDocumentOutline(outline && outline.length > 0);
        }).catch(function(error) {
            console.log("getOutline error: " + error);
        });
        await startLayout();
    }, function (reason) {
        console.error(reason.name + ": " + reason.message);
        channel.onLoadError();
    });
};

/** Lays out the column for the open document and shows the remembered page. */
async function startLayout() {
    const target = Math.min(Math.max(1, channel.getPage()), pdfDoc.numPages);
    buildSlots(pdfDoc.numPages);
    applyInsets();
    firstDrawn = false;
    reportedPage = 0;
    currentPage = target;
    try {
        const page = await ensureCropBox(await pdfDoc.getPage(target));
        slots[target - 1].unit = unitOf(page);
        let zoom = channel.getZoomRatio();
        if (!(zoom > 0)) {
            zoom = getDefaultZoomRatio(page);
            channel.setZoomRatio(zoom);
            zoom = channel.getZoomRatio();
        }
        zoomRatio = zoom;
    } catch (error) {
        console.log("layout error: " + error);
    }
    layoutAll();
    scrollToPage(target);
    measurePages();
}

/**
 * Applies the current system/app UI insets to the page margins without re-rendering, e.g. when
 * the reader enters or leaves full screen. The scroll position is shifted by the same amount so
 * the visible content stays put; at the edges this removes the empty margin instead.
 */
globalThis.updateInsets = () => {
    const oldLeft = parseFloat(pagesDiv.style.paddingLeft) || 0;
    const oldTop = parseFloat(pagesDiv.style.paddingTop) || 0;
    const inset = applyInsets();
    if (inset.left !== oldLeft || inset.top !== oldTop) {
        const pinned = pinnedScrollY === globalThis.scrollY;
        globalThis.scrollBy(inset.left - oldLeft, inset.top - oldTop);
        if (pinned) {
            pinnedScrollY = globalThis.scrollY;
        }
    }
};

/** Turns trimming of white page margins on or off and shows the page again at its default zoom. */
globalThis.setTrimMargins = function (enabled) {
    if (trimMargins === enabled) {
        return;
    }
    trimMargins = enabled;
    // OCR boxes are fractions of the old image, which trimming changes.
    ocrResults.clear();
    if (pdfDoc === null) {
        return;
    }
    invalidateAll();
    for (const slot of slots) {
        slot.unit = null;
    }
    measureGeneration++;
    userZoomed = false;
    const number = currentPage;
    pdfDoc.getPage(number).then(ensureCropBox).then(function (page) {
        slots[number - 1].unit = unitOf(page);
        channel.setZoomRatio(getDefaultZoomRatio(page));
        zoomRatio = channel.getZoomRatio();
        layoutAll();
        scrollToPage(number);
        measurePages();
    }).catch(function (error) {
        console.log("setTrimMargins error: " + error);
    });
};

globalThis.onresize = () => {
    fitPaper();
    if (pdfDoc === null || slots.length === 0) {
        return;
    }
    if (!userZoomed) {
        pdfDoc.getPage(currentPage).then(function (page) {
            const newZoom = getDefaultZoomRatio(page);
            channel.setZoomRatio(newZoom);
            const zoom = channel.getZoomRatio();
            if (zoom !== zoomRatio) {
                applyZoom(zoom, 0, 0);
            }
            queueUpdate();
        }).catch(function (error) {
            console.log("onresize error: " + error);
        });
    } else {
        queueUpdate();
    }
};

/** Text of every page from [from] to the end, as a JSON array, for reading aloud and search. */
globalThis.requestPagesText = async function (requestId, from) {
    const texts = [];
    try {
        for (let number = Math.max(1, from); number <= pdfDoc.numPages; number++) {
            const page = await pdfDoc.getPage(number);
            texts.push(joinTextItems((await page.getTextContent()).items));
            if (slots[number - 1]?.canvas == null) {
                page.cleanup();
            }
        }
    } catch (error) {
        console.log("requestPagesText error: " + error);
    }
    channel.onPageText(requestId, JSON.stringify(texts));
};

/** Highlights the selected text; returns its page, text and boxes as JSON, or "". */
globalThis.highlightSelection = function () {
    const found = annotations.selectionForHighlight();
    return found === null ? "" : JSON.stringify(found);
};

/** Redraws the highlights and handwriting after the app changed them. */
globalThis.refreshMarks = function () {
    annotations.refresh();
};

/** Turns S Pen writing on or off: {enabled, tool: "pen" | "highlighter" | "eraser", color}. */
globalThis.setInkMode = function (options) {
    annotations.setInkMode(options);
};

globalThis.undoInk = function () {
    return annotations.undoInk();
};

globalThis.clearInk = function () {
    annotations.clearInk();
};

/** Id of the highlight the user just tapped, or "". */
globalThis.takeMarkTap = function () {
    return annotations.takeMarkTap();
};

/** Marks the sentence being read aloud on the page. */
globalThis.markSpoken = function (sentence) {
    return annotations.markSpoken(sentence);
};

/** Sends the app a copy of the document with the highlights and handwriting written into it. */
globalThis.exportWithNotes = async function () {
    try {
        const bytes = await saveWithNotes(pdfDoc, (page) => ({
            highlights: JSON.parse(channel.getMarks(page)),
            strokes: JSON.parse(channel.getInk(page)),
        }));
        // Sent in pieces: one huge string would not fit through the bridge.
        const size = 3 * 256 * 1024;
        for (let start = 0; start < bytes.length; start += size) {
            const piece = bytes.subarray(start, start + size);
            let binary = "";
            for (let i = 0; i < piece.length; i += 0x8000) {
                binary += String.fromCharCode(...piece.subarray(i, i + 0x8000));
            }
            channel.exportChunk(btoa(binary));
        }
        channel.exportDone(true);
    } catch (error) {
        console.log("export error: " + error);
        channel.exportDone(false);
    }
};
