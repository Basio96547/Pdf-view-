import "./polyfill.js";
import {
    GlobalWorkerOptions,
    PasswordResponses,
    TextLayer,
    getDocument,
} from "pdfjs-dist";
import { getSimplifiedOutline } from "./outline.js";
import { applyReadingMode } from "./paper.js";
import { fitSize, joinTextItems } from "./ai.js";
import { dropCoveredLines, fillOcrLayer, parseOcrLines } from "./ocr.js";
import { contentBounds, cropViewBox } from "./trim.js";
import { createAnnotationLayers } from "./annotations.js";
import { guardSelection } from "./selection.js";

GlobalWorkerOptions.workerSrc = "/viewer/js/worker.js";

let pdfDoc = null;
let outlineAbort = new AbortController();
let pageRendering = false;
let renderPending = false;
let renderPendingZoom = 0;
// The kind of render in progress (0 page change, 1 zoom end, 2 pinch preview).
let renderingZoom = 0;
// Set while pdf.js waits for a password; calling it retries the same loading task.
let passwordCallback = null;
const canvas = document.getElementById("content");
const container = document.getElementById("container");
let orientationDegrees = 0;
let zoomRatio = 1;
let textLayerDiv = document.getElementById("text");
const ocrLayer = document.getElementById("ocr");
// OCR lines per "page:orientation", and the page each pending OCR request was made for.
const ocrResults = new Map();
const ocrRequests = new Map();
let shownPage = 0;
let measureContext = null;
let task = null;

let newPageNumber = 0;
let newZoomRatio = 1;
let useRender;

const cache = [];
const maxCached = 6;

// Trimming of white page margins: page number -> trimmed view box, or null for the full page.
let trimMargins = false;
const cropBoxes = new Map();
// Longest side, in pixels, of the small rendering used to find the printed area.
const TRIM_SAMPLE_SIDE = 400;

let isTextLayerVisible = false;
let userZoomed = false;

// Highlights, S Pen handwriting and the sentence being read aloud, over the page shown.
const annotations = createAnnotationLayers({
    canvas,
    place: setLayerTransform,
    textLayer: () => textLayerDiv,
});

function maybeRenderNextPage() {
    if (renderPending) {
        pageRendering = false;
        renderPending = false;
        renderPage(channel.getPage(), renderPendingZoom, false);
        return true;
    }
    return false;
}

function handleRenderingError(error) {
    console.log("rendering error: " + error);

    pageRendering = false;
    maybeRenderNextPage();
}

function doPrerender(pageNumber, prerenderTrigger) {
    if (useRender) {
        if (pageNumber + 1 <= pdfDoc.numPages) {
            renderPage(pageNumber + 1, false, true, pageNumber);
        } else if (pageNumber - 1 > 0) {
            renderPage(pageNumber - 1, false, true, pageNumber);
        }
    } else if (pageNumber === prerenderTrigger + 1) {
        if (prerenderTrigger - 1 > 0) {
            renderPage(prerenderTrigger - 1, false, true, prerenderTrigger);
        }
    }
}

function display(newCanvas, zoom, pageNumber) {
    // The overlays (text, highlights, ink, OCR) still belong to the previous image; hide them until
    // the new page's layers are ready, so nothing is selected or drawn on the wrong page.
    if (pageNumber !== shownPage) {
        textLayerDiv.hidden = true;
        annotations.hide();
    }
    shownPage = pageNumber;
    canvas.height = newCanvas.height;
    canvas.width = newCanvas.width;
    canvas.style.height = newCanvas.style.height;
    canvas.style.width = newCanvas.style.width;
    canvas.getContext("2d", { alpha: false }).drawImage(newCanvas, 0, 0);
    ocrLayer.hidden = true;
    if (!zoom) {
        scrollTo(0, 0);
    }
}

function setLayerTransform(pageWidth, pageHeight, layerDiv) {
    const cs = globalThis.getComputedStyle(canvas);
    const insetLeft = parseFloat(cs.paddingLeft) || 0;
    const insetTop = parseFloat(cs.paddingTop) || 0;
    const insetRight = parseFloat(cs.paddingRight) || 0;
    const insetBottom = parseFloat(cs.paddingBottom) || 0;

    const isOverflownY = canvas.clientHeight > document.body.clientHeight;
    const isOverflownX = canvas.clientWidth > document.body.clientWidth;
    // Translate the text layer to stay aligned with the rendered page including canvas insets and
    // grid centering effects.
    const translate = {
        X: isOverflownX
            ? insetLeft - (document.body.clientWidth - pageWidth) / 2
            : (insetLeft - insetRight) / 2,
        Y: isOverflownY
            ? insetTop - (document.body.clientHeight - pageHeight) / 2
            : (insetTop - insetBottom) / 2
    };
    layerDiv.style.translate = `${translate.X}px ${translate.Y}px`;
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

function getDefaultZoomRatio(page, degrees) {
    const totalRotation = (degrees + page.rotate) % 360;
    const viewport = pageViewport(page, 1, totalRotation);
    const widthZoomRatio = document.body.clientWidth / viewport.width;
    const heightZoomRatio = document.body.clientHeight / viewport.height;
    return Math.max(Math.min(widthZoomRatio, heightZoomRatio, channel.getMaxZoomRatio()), channel.getMinZoomRatio());
}

function renderPage(pageNumber, zoom, prerender, prerenderTrigger = 0) {
    pageRendering = true;
    renderingZoom = prerender ? 0 : zoom;
    useRender = !prerender;

    newPageNumber = pageNumber;
    newZoomRatio = channel.getZoomRatio();
    orientationDegrees = channel.getDocumentOrientationDegrees();
    console.log("page: " + pageNumber + ", zoom: " + newZoomRatio +
                ", orientationDegrees: " + orientationDegrees + ", prerender: " + prerender);
    for (let i = 0; !zoom && i < cache.length; i++) {
        const cached = cache[i];
        if (cached.pageNumber === pageNumber && cached.zoomRatio === newZoomRatio &&
                cached.orientationDegrees === orientationDegrees && cached.trimMargins === trimMargins) {
            if (useRender) {
                cache.splice(i, 1);
                cache.push(cached);

                display(cached.canvas, zoom, pageNumber);
                zoomRatio = newZoomRatio;

                textLayerDiv.replaceWith(cached.textLayerDiv);
                textLayerDiv = cached.textLayerDiv;
                setLayerTransform(cached.pageWidth, cached.pageHeight, textLayerDiv);
                container.style.setProperty("--scale-factor", newZoomRatio.toString());
                textLayerDiv.hidden = false;
                updateOcrLayer(pageNumber);
                annotations.show(pageNumber, cached.viewport);
            }

            pageRendering = false;
            doPrerender(pageNumber, prerenderTrigger);
            return;
        }
    }

    // A render started before trimming was toggled must not be cached as the new state.
    const trimAtStart = trimMargins;
    pdfDoc.getPage(pageNumber).then(ensureCropBox).then(function(page) {
        if (maybeRenderNextPage()) {
            return;
        }

        const defaultZoomRatio = getDefaultZoomRatio(page, orientationDegrees);

        if (newZoomRatio === 0) {
            zoomRatio = defaultZoomRatio;
            newZoomRatio = defaultZoomRatio;
            channel.setZoomRatio(defaultZoomRatio);
        }

        const totalRotation = (orientationDegrees + page.rotate) % 360;
        const viewport = pageViewport(page, newZoomRatio, totalRotation);

        const scaleFactor = newZoomRatio / zoomRatio;
        const ratio = globalThis.devicePixelRatio;

        if (useRender) {
            if (newZoomRatio !== zoomRatio) {
                canvas.style.height = viewport.height + "px";
                canvas.style.width = viewport.width + "px";
            }
            zoomRatio = newZoomRatio;
        }

        if (zoom === 1 || zoom === 2) {
            // Focus point in CSS px, in viewport coordinates.
            const focusX = zoom === 2
                ? channel.getZoomFocusX() / ratio
                : globalThis.innerWidth / 2;
            const focusY = zoom === 2
                ? channel.getZoomFocusY() / ratio
                : globalThis.innerHeight / 2;

            // focus relative to page origin, rather than screen origin
            const globalFocusX = focusX + globalThis.scrollX;
            const globalFocusY = focusY + globalThis.scrollY;

            const translationFactor = scaleFactor - 1;
            scrollBy(globalFocusX * translationFactor, globalFocusY * translationFactor);

            if (zoom === 2) {
                textLayerDiv.hidden = true;
                ocrLayer.hidden = true;
                annotations.hide();
                pageRendering = false;
                return;
            }
        }

        const resolutionY = viewport.height * ratio;
        const resolutionX = viewport.width * ratio;
        const renderPixels = resolutionY * resolutionX;

        let newViewport = viewport;
        const maxRenderPixels = channel.getMaxRenderPixels();
        if (renderPixels > maxRenderPixels) {
            console.log(`resolution ${renderPixels} exceeds maximum allowed ${maxRenderPixels}`);
            const adjustedScale = Math.sqrt(maxRenderPixels / renderPixels);
            newViewport = pageViewport(page, newZoomRatio * adjustedScale, totalRotation);
        }

        const newCanvas = document.createElement("canvas");
        newCanvas.height = newViewport.height * ratio;
        newCanvas.width = newViewport.width * ratio;
        // use original viewport height for CSS zoom
        newCanvas.style.height = viewport.height + "px";
        newCanvas.style.width = viewport.width + "px";
        const newContext = newCanvas.getContext("2d", { alpha: false });
        newContext.scale(ratio, ratio);

        // Add padding to the canvas to allow the page to be scrolled bellow/above any
        // system/app ui that might be visible.
        canvas.style.paddingLeft = (channel.getInsetLeft() / ratio) + "px";
        canvas.style.paddingTop = (channel.getInsetTop() / ratio) + "px";
        canvas.style.paddingRight = (channel.getInsetRight() / ratio) + "px";
        canvas.style.paddingBottom = (channel.getInsetBottom() / ratio) + "px";

        task = page.render({
            canvasContext: newContext,
            viewport: newViewport
        });

        task.promise.then(function() {
            task = null;

            let rendered = false;
            function render() {
                if (!useRender || rendered) {
                    return;
                }
                display(newCanvas, zoom, pageNumber);
                rendered = true;
            }
            render();

            const newTextLayerDiv = textLayerDiv.cloneNode();
            const textLayer = new TextLayer({
                textContentSource: page.streamTextContent(),
                container: newTextLayerDiv,
                viewport: viewport
            });
            task = {
                promise: textLayer.render(),
                cancel: () => textLayer.cancel()
            };
            task.promise.then(function() {
                task = null;

                render();

                setLayerTransform(viewport.width, viewport.height, newTextLayerDiv);
                if (useRender) {
                    textLayerDiv.replaceWith(newTextLayerDiv);
                    textLayerDiv = newTextLayerDiv;
                    container.style.setProperty("--scale-factor", newZoomRatio.toString());
                    textLayerDiv.hidden = false;
                    updateOcrLayer(pageNumber);
                    annotations.show(pageNumber, viewport);
                }

                const renderedTrim = trimAtStart;
                for (let i = cache.length - 1; i >= 0; i--) {
                    const old = cache[i];
                    if (old.pageNumber === pageNumber && old.zoomRatio === newZoomRatio &&
                            old.orientationDegrees === orientationDegrees && old.trimMargins === renderedTrim) {
                        cache.splice(i, 1);
                    }
                }
                if (cache.length === maxCached) {
                    cache.shift();
                }
                cache.push({
                    trimMargins: renderedTrim,
                    pageNumber: pageNumber,
                    zoomRatio: newZoomRatio,
                    orientationDegrees: orientationDegrees,
                    canvas: newCanvas,
                    textLayerDiv: newTextLayerDiv,
                    pageWidth: viewport.width,
                    pageHeight: viewport.height,
                    viewport: viewport
                });

                pageRendering = false;
                doPrerender(pageNumber, prerenderTrigger);
            }).catch(handleRenderingError);
        }).catch(handleRenderingError);
    }).catch(handleRenderingError);
}

globalThis.onRenderPage = function (zoom) {
    if (zoom === 1 || zoom === 2) {
        userZoomed = true;
    }

    if (pageRendering) {
        // The render in progress already shows this: keep it, unless it is only a pinch preview
        // and a full render is now asked for.
        if (newPageNumber === channel.getPage() && newZoomRatio === channel.getZoomRatio() &&
                orientationDegrees === channel.getDocumentOrientationDegrees() &&
                !(renderingZoom === 2 && zoom !== 2)) {
            useRender = true;
            renderPending = false;
            return;
        }

        // Merge with a waiting request: a page change (0) beats a zoom end (1), which beats a
        // pinch preview (2), so a pinch never cancels drawing the new page.
        renderPendingZoom = renderPending ? Math.min(renderPendingZoom, zoom) : zoom;
        renderPending = true;
        if (task !== null) {
            task.cancel();
            task = null;
        }
    } else {
        renderPage(channel.getPage(), zoom, false);
    }
};

guardSelection(document);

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
    return globalThis.getSelection().toString();
};

globalThis.requestPageText = function (requestId) {
    pdfDoc.getPage(channel.getPage()).then(function (page) {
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
        const current = channel.getPage();
        const parts = [];
        let length = 0;
        for (let number = 1; number <= pdfDoc.numPages && length < maxChars; number++) {
            const page = await pdfDoc.getPage(number);
            const text = joinTextItems((await page.getTextContent()).items);
            if (number !== current) {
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

function measureText(text, fontSize) {
    if (measureContext === null) {
        measureContext = document.createElement("canvas").getContext("2d");
    }
    measureContext.font = fontSize + "px sans-serif";
    return measureContext.measureText(text).width;
}

/** Shows the recognized text of the page on screen, if there is any, laid over the page. */
function updateOcrLayer(pageNumber) {
    shownPage = pageNumber;
    const lines = ocrResults.get(pageNumber + ":" + orientationDegrees);
    if (lines === undefined || lines.length === 0) {
        ocrLayer.replaceChildren();
        ocrLayer.hidden = true;
        return;
    }
    const width = parseFloat(canvas.style.width) || canvas.clientWidth;
    const height = parseFloat(canvas.style.height) || canvas.clientHeight;
    ocrLayer.style.width = width + "px";
    ocrLayer.style.height = height + "px";
    setLayerTransform(width, height, ocrLayer);
    fillOcrLayer(ocrLayer, lines, width, height, measureText);
    ocrLayer.hidden = false;
}

/** Boxes of the PDF's own text on screen, as fractions of the page picture. */
function existingTextRects() {
    const box = canvas.getBoundingClientRect();
    const cs = globalThis.getComputedStyle(canvas);
    const left = box.left + (parseFloat(cs.paddingLeft) || 0);
    const top = box.top + (parseFloat(cs.paddingTop) || 0);
    const width = parseFloat(canvas.style.width) || canvas.clientWidth;
    const height = parseFloat(canvas.style.height) || canvas.clientHeight;
    if (width <= 0 || height <= 0) {
        return [];
    }
    const rects = [];
    for (const span of textLayerDiv.querySelectorAll("span")) {
        if (span.textContent.trim() === "") {
            continue;
        }
        const r = span.getBoundingClientRect();
        rects.push({
            left: (r.left - left) / width,
            top: (r.top - top) / height,
            right: (r.right - left) / width,
            bottom: (r.bottom - top) / height,
        });
    }
    return rects;
}

function pageImageBase64(maxSide) {
    const size = fitSize(canvas.width, canvas.height, maxSide);
    const copy = document.createElement("canvas");
    copy.width = size.width;
    copy.height = size.height;
    const context = copy.getContext("2d", { alpha: false });
    context.fillStyle = "#ffffff";
    context.fillRect(0, 0, size.width, size.height);
    context.drawImage(canvas, 0, 0, size.width, size.height);
    const dataUrl = copy.toDataURL("image/jpeg", 0.9);
    return dataUrl.substring(dataUrl.indexOf(",") + 1);
}

/** Sends a picture of the page for OCR; the result comes back through applyOcrResult. */
globalThis.requestOcrImage = function (requestId, maxSide) {
    try {
        ocrRequests.set(requestId, {
            page: shownPage || channel.getPage(),
            orientation: orientationDegrees,
        });
        channel.onPageImage(requestId, pageImageBase64(maxSide));
    } catch (error) {
        console.log("requestOcrImage error: " + error);
        channel.onPageImage(requestId, "");
    }
};

/** Lays the recognized lines over the page. Returns how many lines were added. */
globalThis.applyOcrResult = function (requestId, value) {
    const request = ocrRequests.get(requestId);
    ocrRequests.delete(requestId);
    if (request === undefined) {
        return 0;
    }
    const onScreen = request.page === shownPage && request.orientation === orientationDegrees;
    const lines = dropCoveredLines(parseOcrLines(value), onScreen ? existingTextRects() : []);
    ocrResults.set(request.page + ":" + request.orientation, lines);
    if (onScreen) {
        updateOcrLayer(shownPage);
    }
    return lines.length;
};

globalThis.requestPageImage = function (requestId, maxSide) {
    try {
        channel.onPageImage(requestId, pageImageBase64(maxSide));
    } catch (error) {
        console.log("requestPageImage error: " + error);
        channel.onPageImage(requestId, "");
    }
};

globalThis.setReadingMode = function (mode) {
    applyReadingMode(mode);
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
    applyReadingMode(channel.getReadingMode());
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

    loadingTask.promise.then(function (newDoc) {
        channel.onLoaded();
        pdfDoc = newDoc;
        cropBoxes.clear();
        annotations.reset();
        trimMargins = channel.getTrimMargins();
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
        renderPage(channel.getPage(), false, false);
    }, function (reason) {
        console.error(reason.name + ": " + reason.message);
        channel.onLoadError();
    });
};

/**
 * Applies the current system/app UI insets to the page margins without re-rendering, e.g. when
 * the reader enters or leaves full screen. The scroll position is shifted by the same amount so
 * the visible content stays put; at the edges this removes the empty margin instead.
 */
globalThis.updateInsets = () => {
    const ratio = globalThis.devicePixelRatio;
    const cs = globalThis.getComputedStyle(canvas);
    const oldLeft = parseFloat(cs.paddingLeft) || 0;
    const oldTop = parseFloat(cs.paddingTop) || 0;
    const left = channel.getInsetLeft() / ratio;
    const top = channel.getInsetTop() / ratio;
    canvas.style.paddingLeft = left + "px";
    canvas.style.paddingTop = top + "px";
    canvas.style.paddingRight = (channel.getInsetRight() / ratio) + "px";
    canvas.style.paddingBottom = (channel.getInsetBottom() / ratio) + "px";
    if (left !== oldLeft || top !== oldTop) {
        scrollBy(left - oldLeft, top - oldTop);
    }
    const width = parseFloat(cs.width);
    const height = parseFloat(cs.height);
    setLayerTransform(width, height, textLayerDiv);
    setLayerTransform(width, height, ocrLayer);
    annotations.reposition();
};

/** Turns trimming of white page margins on or off and shows the page again at its default zoom. */
globalThis.setTrimMargins = function (enabled) {
    if (trimMargins === enabled) {
        return;
    }
    trimMargins = enabled;
    cache.length = 0;
    // OCR boxes are fractions of the old image, which trimming changes.
    ocrResults.clear();
    if (pdfDoc === null) {
        return;
    }
    userZoomed = false;
    pdfDoc.getPage(channel.getPage()).then(ensureCropBox).then(function (page) {
        channel.setZoomRatio(getDefaultZoomRatio(page, channel.getDocumentOrientationDegrees()));
        globalThis.onRenderPage(0);
    }).catch(function (error) {
        console.log("setTrimMargins error: " + error);
    });
};

globalThis.onresize = () => {
    // clientWidth and clientHeight include the canvas padding.
    const canvasStyle = globalThis.getComputedStyle(canvas);
    setLayerTransform(parseFloat(canvasStyle.width), parseFloat(canvasStyle.height), textLayerDiv);
    setLayerTransform(parseFloat(canvasStyle.width), parseFloat(canvasStyle.height), ocrLayer);
    annotations.reposition();
    if (pdfDoc !== null && !userZoomed) {
        const pageNumber = channel.getPage();
        pdfDoc.getPage(pageNumber).then(function(page) {
            const degrees = channel.getDocumentOrientationDegrees();
            const newDefaultZoom = getDefaultZoomRatio(page, degrees);
            channel.setZoomRatio(newDefaultZoom);
            globalThis.onRenderPage(0);
        }).catch(function(err) {
            console.log("onresize error: " + err);
        });
    }
};

/** Text of every page from [from] to the end, as a JSON array, for reading aloud and search. */
globalThis.requestPagesText = async function (requestId, from) {
    const texts = [];
    try {
        const current = channel.getPage();
        for (let number = Math.max(1, from); number <= pdfDoc.numPages; number++) {
            const page = await pdfDoc.getPage(number);
            texts.push(joinTextItems((await page.getTextContent()).items));
            if (number !== current) {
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
