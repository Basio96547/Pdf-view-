// Paper reading mode.
//
// pdf.js draws pages with a pure white background and pure black text. In paper mode every picture
// pixel p becomes ink + (sheet - ink) * p: white turns into the sheet, black into soft ink, and
// everything between lies on the line from one to the other. Two ordinary blends give exactly that
// without touching the picture, so what is exported, shared or sent for OCR stays as it was:
//
//   1. the picture is multiplied over the page's own background, the underlay
//      (sheet - ink) / (1 - ink), which carries the fibres of the paper;
//   2. a layer of the ink colour is laid over it with `screen`, which lifts black to ink.
//
// The fibres are a relief under a lamp at the top left, one texel per screen pixel, so they look
// like paper on a dense phone screen and not like enlarged noise. They belong to the page and move
// with it.

export const DEFAULT_READING_MODE = "paper";

export const READING_MODES = {
    // Book paper and soft ink, 12.6:1.
    paper: { sheet: [244, 236, 219], ink: [43, 39, 35] },
    // The same paper, warmer and about a third darker, for dim rooms: 9:1.
    warm: { sheet: [222, 201, 158], ink: [50, 39, 28] },
    // Original pdf.js rendering, no tint or texture.
    off: null,
};

export const DEFAULT_TEXTURE = 1;
/** Strongest texture on offer. With it the relief stays under 2% RMS, where text is not disturbed. */
export const MAX_TEXTURE = 1.2;

/** Edge of the relief tile, in screen pixels. */
export const GRAIN_SIZE = 512;
/** Strength of the relief (RMS, as a part of the sheet's own value) at texture 1. */
const RELIEF_RMS = 0.016;
/** The relief is cut off this many RMS from the mean, so no pixel stands out. */
const RELIEF_LIMIT = 3.9;

// Slow clouds of the pulp: a small picture stretched over many screen pixels.
const CLOUD_SIZE = 128;
const CLOUD_CSS_SIZE = 700;
/** How much the clouds change the sheet, for a cloud value of 1. */
const CLOUD_GAIN = 0.0132;
/** Clouds only darken, so the sheet starts this much lighter to keep its mean value. */
const CLOUD_MEAN = 0.008;

/** Edge of the picture of wet fibres shown at the front of a soak. */
const SOAK_TILE_SIZE = 256;

const SEED = 90210;
// Fibres on a tile of GRAIN_SIZE; smaller tiles get their share.
const FIBRES = 1500;

export function normalizeReadingMode(mode) {
    return Object.hasOwn(READING_MODES, mode) ? mode : DEFAULT_READING_MODE;
}

/** Texture strength from 0 (smooth) to [MAX_TEXTURE]; anything that is not a number is the default. */
export function normalizeTexture(texture) {
    return Number.isFinite(texture) ? Math.min(MAX_TEXTURE, Math.max(0, texture)) : DEFAULT_TEXTURE;
}

/** Colour under the picture, per channel 0-255: `screen` with the ink turns it into the sheet. */
export function underlay({ sheet, ink }) {
    return sheet.map((value, i) => (value - ink[i]) / (255 - ink[i]) * 255);
}

/** Edge of the relief tile in CSS pixels, so that one texel covers one screen pixel. */
export function grainCssSize(devicePixelRatio) {
    return GRAIN_SIZE / (devicePixelRatio > 0 ? devicePixelRatio : 1);
}

/** Small deterministic random numbers in 0-1, so the paper looks the same every time. */
function randomFrom(seed) {
    let state = seed;
    return function () {
        state = state * 16807 % 2147483647;
        return state / 2147483647;
    };
}

/**
 * Draws one fibre into [field]: a curved stroke [width] pixels wide mixed towards [shade], wrapped
 * round the tile's edges. [cover] and [touched] are scratch space.
 */
function drawFibre(field, size, fibre, cover, touched) {
    const { x, y, angle, length, bend, width, shade, alpha } = fibre;
    const midX = x + Math.cos(angle + bend) * length / 2;
    const midY = y + Math.sin(angle + bend) * length / 2;
    const endX = x + Math.cos(angle) * length;
    const endY = y + Math.sin(angle) * length;
    const steps = Math.max(2, Math.ceil(length / 5));
    const reach = width / 2 + 0.5;
    touched.length = 0;
    let fromX = x;
    let fromY = y;
    for (let step = 1; step <= steps; step++) {
        const t = step / steps;
        const u = 1 - t;
        const toX = u * u * x + 2 * u * t * midX + t * t * endX;
        const toY = u * u * y + 2 * u * t * midY + t * t * endY;
        const dx = toX - fromX;
        const dy = toY - fromY;
        const square = dx * dx + dy * dy || 1;
        const lastX = Math.ceil(Math.max(fromX, toX) + reach);
        const lastY = Math.ceil(Math.max(fromY, toY) + reach);
        for (let py = Math.floor(Math.min(fromY, toY) - reach); py < lastY; py++) {
            for (let px = Math.floor(Math.min(fromX, toX) - reach); px < lastX; px++) {
                // Distance of the pixel's centre from this piece of the fibre.
                const along = Math.min(1, Math.max(0,
                    ((px + 0.5 - fromX) * dx + (py + 0.5 - fromY) * dy) / square));
                const offX = px + 0.5 - fromX - along * dx;
                const offY = py + 0.5 - fromY - along * dy;
                const covered = Math.min(1, width, reach - Math.sqrt(offX * offX + offY * offY));
                if (covered > 0) {
                    const index = (py % size + size) % size * size + (px % size + size) % size;
                    if (cover[index] === 0) {
                        touched.push(index);
                    }
                    cover[index] = Math.max(cover[index], covered);
                }
            }
        }
        fromX = toX;
        fromY = toY;
    }
    for (const index of touched) {
        field[index] += (shade - field[index]) * alpha * cover[index];
        cover[index] = 0;
    }
}

/** Pressed pulp seen from above: heights around 0.5 made of many light and dark fibres. */
function fibreField(size, random) {
    const field = new Float32Array(size * size).fill(0.5);
    const cover = new Float32Array(size * size);
    const touched = [];
    const count = Math.round(FIBRES * (size / GRAIN_SIZE) ** 2);
    for (let i = 0; i < count; i++) {
        const x = random() * size;
        const y = random() * size;
        const angle = random() * 2 * Math.PI;
        const length = 10 + random() * random() * 70;
        const bend = (random() - 0.5) * 1.3;
        const width = 0.7 + random() * 1.5;
        const shade = random() < 0.56 ? 1 : 0;
        const alpha = 0.05 + random() * 0.16;
        drawFibre(field, size, { x, y, angle, length, bend, width, shade, alpha }, cover, touched);
    }
    return field;
}

/** Adds smooth noise with one random value every [cell] pixels; it repeats with the tile. */
function addNoise(field, size, random, cell, amount) {
    const cells = size / cell;
    const grid = Float32Array.from({ length: cells * cells }, random);
    const smooth = (t) => t * t * (3 - 2 * t);
    for (let y = 0; y < size; y++) {
        const row = Math.floor(y / cell);
        const below = (row + 1) % cells;
        const b = smooth(y / cell - row);
        for (let x = 0; x < size; x++) {
            const column = Math.floor(x / cell);
            const right = (column + 1) % cells;
            const a = smooth(x / cell - column);
            const top = grid[row * cells + column] * (1 - a) + grid[row * cells + right] * a;
            const bottom = grid[below * cells + column] * (1 - a) + grid[below * cells + right] * a;
            field[y * size + x] += amount * (top * (1 - b) + bottom * b - 0.5);
        }
    }
}

/** Moves the mean of [field] to 0 and scales it to an RMS of 1. */
function normalizeField(field) {
    let sum = 0;
    for (const value of field) {
        sum += value;
    }
    const mean = sum / field.length;
    let squares = 0;
    for (const value of field) {
        squares += (value - mean) ** 2;
    }
    const rms = Math.sqrt(squares / field.length) || 1;
    return field.map((value) => (value - mean) / rms);
}

/**
 * The surface of the paper lit from the top left, as a tile without seams: mean 0, RMS 1.
 *
 * @param {number} size tile edge in pixels, a multiple of 8
 * @returns {Float32Array}
 */
export function paperRelief(size = GRAIN_SIZE, seed = SEED) {
    const random = randomFrom(seed);
    const height = fibreField(size, random);
    for (let i = 0; i < height.length; i++) {
        height[i] += (random() - 0.5) * 0.05;
    }
    addNoise(height, size, random, 4, 0.16);
    addNoise(height, size, random, 8, 0.16);
    const light = new Float32Array(size * size);
    for (let y = 0; y < size; y++) {
        const above = (y + size - 1) % size * size;
        const below = (y + 1) % size * size;
        for (let x = 0; x < size; x++) {
            // How much the surface leans towards the lamp, and a little of the height itself.
            light[y * size + x] = (height[y * size + (x + 1) % size] - height[y * size + (x + size - 1) % size]) * 0.6 +
                (height[below + x] - height[above + x]) * 0.8 +
                (height[y * size + x] - 0.5) * 0.35;
        }
    }
    return normalizeField(light).map((value) => Math.min(RELIEF_LIMIT, Math.max(-RELIEF_LIMIT, value)));
}

/**
 * Opaque RGBA pixels of the page background: the underlay of [mode] carrying [relief], such that the
 * finished white page is sheet * (1 + relief * strength).
 */
export function grainPixels(mode, texture, relief = paperRelief()) {
    const { sheet, ink } = READING_MODES[mode];
    const strength = RELIEF_RMS * normalizeTexture(texture);
    const lift = 1 - CLOUD_MEAN * Math.min(1, normalizeTexture(texture));
    const pixels = new Uint8ClampedArray(relief.length * 4);
    for (let i = 0; i < relief.length; i++) {
        const light = 1 + relief[i] * strength;
        for (let c = 0; c < 3; c++) {
            pixels[i * 4 + c] = (sheet[c] * light - ink[c]) / (255 - ink[c]) * 255 / lift;
        }
        pixels[i * 4 + 3] = 255;
    }
    return pixels;
}

/** RGBA pixels of the clouds: black, more or less transparent, to be stretched over the page. */
export function cloudPixels(texture, seed = SEED) {
    const random = randomFrom(seed + 1);
    const clouds = new Float32Array(CLOUD_SIZE * CLOUD_SIZE);
    addNoise(clouds, CLOUD_SIZE, random, 32, 1);
    addNoise(clouds, CLOUD_SIZE, random, 16, 0.7);
    addNoise(clouds, CLOUD_SIZE, random, 8, 0.45);
    const strength = Math.min(1, normalizeTexture(texture));
    const pixels = new Uint8ClampedArray(clouds.length * 4);
    for (let i = 0; i < clouds.length; i++) {
        pixels[i * 4 + 3] = (CLOUD_MEAN - clouds[i] * CLOUD_GAIN) * strength * 255;
    }
    return pixels;
}

/**
 * RGBA pixels of the wet fibres at the front of a soak: the fibres of the paper, enlarged, that
 * have already drawn up the colour, in patches. Black, more or less transparent.
 */
export function wetFibrePixels(seed = SEED) {
    const random = randomFrom(seed);
    const field = fibreField(SOAK_TILE_SIZE, random);
    addNoise(field, SOAK_TILE_SIZE, random, 32, 0.5);
    addNoise(field, SOAK_TILE_SIZE, random, 8, 0.2);
    const pixels = new Uint8ClampedArray(field.length * 4);
    for (let i = 0; i < field.length; i++) {
        pixels[i * 4 + 3] = (field[i] - 0.5) * 5 * 255;
    }
    return pixels;
}

/** Radius at which a circle around (x, y) covers a [width] by [height] box. */
export function soakRadius(x, y, width, height) {
    return Math.hypot(Math.max(x, width - x), Math.max(y, height - y));
}

// --- The page in the viewer ---

/** Length of the soak, the same as the animation in main.css. */
const SOAK_MS = 900;
/** The front of the soak is this deep, so it starts and ends that far outside (see main.css). */
const SOAK_FRONT = 150;

let relief = null;
/** Pictures made so far: "mode|texture" -> promise of {grain, clouds} blob addresses. */
const tiles = new Map();
/** Promise of the wet fibres at the front of a soak, once they were asked for. */
let wetFibres = null;
/** What the pages show now; mode is null until the first document. */
let shown = { mode: null, texture: DEFAULT_TEXTURE };

function pictureUrl(pixels, size) {
    const canvas = document.createElement("canvas");
    canvas.width = size;
    canvas.height = size;
    const context = canvas.getContext("2d");
    const image = context.createImageData(size, size);
    image.data.set(pixels);
    context.putImageData(image, 0, 0);
    return new Promise(function (resolve, reject) {
        canvas.toBlob(function (blob) {
            if (blob === null) {
                reject(new Error("no picture"));
                return;
            }
            const url = URL.createObjectURL(blob);
            // Decoded before it is used, so the fibres come together with the colour.
            const picture = new Image();
            picture.src = url;
            picture.decode().then(() => resolve(url), reject);
        }, "image/png");
    });
}

/** Makes the wet fibres for the front of a soak ready for main.css, once. */
function prepareFibres() {
    wetFibres ??= pictureUrl(wetFibrePixels(), SOAK_TILE_SIZE).then(function (url) {
        document.documentElement.style.setProperty("--soak-fibres", `url("${url}")`);
    }).catch(function (error) {
        // The front is then a plain soft edge.
        console.log("soak error: " + error);
    });
    return wetFibres;
}

/** The tiles of a look, or null when it has none (original pages, or smooth paper). */
function tilesFor(mode, texture) {
    if (READING_MODES[mode] === null || texture === 0) {
        return Promise.resolve(null);
    }
    const key = mode + "|" + texture;
    if (!tiles.has(key)) {
        relief ??= paperRelief();
        tiles.set(key, Promise.all([
            pictureUrl(grainPixels(mode, texture, relief), GRAIN_SIZE),
            pictureUrl(cloudPixels(texture), CLOUD_SIZE),
        ]).then(([grain, clouds]) => ({ grain, clouds })).catch(function (error) {
            // The paper is then smooth; the colours do not need the tiles.
            console.log("paper error: " + error);
            tiles.delete(key);
            return null;
        }));
    }
    return tiles.get(key);
}

function rgb(color) {
    return `rgb(${color.map((value) => value.toFixed(2)).join(" ")})`;
}

/** Gives every page the look: the variables are used by .page in main.css. */
function show(mode, pictures) {
    const root = document.documentElement;
    const paper = READING_MODES[mode];
    root.classList.toggle("reading-paper", paper !== null);
    if (paper === null) {
        for (const name of ["--paper-color", "--paper-ink", "--paper-image"]) {
            root.style.removeProperty(name);
        }
        document.body.style.removeProperty("background-color");
        return;
    }
    root.style.setProperty("--paper-color", rgb(underlay(paper)));
    root.style.setProperty("--paper-ink", rgb(paper.ink));
    root.style.setProperty("--paper-image",
        pictures === null ? "none" : `url("${pictures.clouds}"), url("${pictures.grain}")`);
    fitPaper();
    // Around the pages the same paper shows a little darker.
    document.body.style.backgroundColor = `color-mix(in srgb, ${rgb(paper.sheet)}, #000 14%)`;
}

/** Sizes the tiles for the screen's density, which changes when the window moves to another one. */
export function fitPaper() {
    document.documentElement.style.setProperty("--paper-image-size",
        `${CLOUD_CSS_SIZE}px, ${grainCssSize(globalThis.devicePixelRatio)}px`);
}

function canSoak() {
    return document.visibilityState === "visible" &&
        !globalThis.matchMedia("(prefers-reduced-motion: reduce)").matches;
}

/** Calls [end] when the reader touches the page or uses a key. Returns a function to stop waiting. */
function atFirstTouch(end) {
    const waiting = new AbortController();
    for (const type of ["pointerdown", "wheel", "keydown"]) {
        globalThis.addEventListener(type, end, { capture: true, passive: true, signal: waiting.signal });
    }
    return () => waiting.abort();
}

function setSoakOrigin(element, x, y, width, height) {
    element.style.setProperty("--soak-x", x + "px");
    element.style.setProperty("--soak-y", y + "px");
    element.style.setProperty("--soak-end", (soakRadius(x, y, width, height) + SOAK_FRONT) + "px");
}

/**
 * Shows the pages in a reading mode. Unknown modes fall back to the default one. When the mode
 * changes on pages already on screen, the new paper soaks in from the screen point [origin]; the
 * first look, a new texture alone, and phones set to less motion change at once.
 *
 * @param {string} mode one of the keys of READING_MODES
 * @param {number} [texture] strength of the fibres, 0 to MAX_TEXTURE
 * @param {{x: number, y: number} | null} [origin] in CSS pixels
 * @returns {Promise<string>} the mode that was applied, once the pages show it
 */
export async function applyReadingMode(mode, texture, origin = null) {
    const wanted = { mode: normalizeReadingMode(mode), texture: normalizeTexture(texture) };
    if (wanted.mode === shown.mode && wanted.texture === shown.texture) {
        return wanted.mode;
    }
    const first = shown.mode === null;
    const soaks = !first && wanted.mode !== shown.mode && origin !== null && canSoak() &&
        typeof document.startViewTransition === "function";
    shown = wanted;
    if (first) {
        // The colours do not wait for the fibres, or the page would flash white. Making the fibres
        // takes a moment, and opening the document goes first.
        show(wanted.mode, null);
        await new Promise((resolve) => globalThis.setTimeout(resolve));
    }
    const [pictures] = await Promise.all([
        tilesFor(wanted.mode, wanted.texture),
        first || soaks ? prepareFibres() : null,
    ]);
    if (shown !== wanted) {
        // Changed again meanwhile.
        return wanted.mode;
    }
    if (!soaks) {
        show(wanted.mode, pictures);
        return wanted.mode;
    }
    const root = document.documentElement;
    setSoakOrigin(root, origin.x, origin.y, globalThis.innerWidth, globalThis.innerHeight);
    const transition = document.startViewTransition(() => show(wanted.mode, pictures));
    const ignoreTouches = atFirstTouch(() => transition.skipTransition());
    // Skipped (by a touch, a turned phone or a second change) is fine: the new look is then simply there.
    transition.ready.catch(() => {});
    transition.finished.catch(() => {}).then(ignoreTouches);
    await transition.updateCallbackDone;
    return wanted.mode;
}

/**
 * Lets the print of the first page drawn soak into the blank sheet, from the screen point [origin].
 * Only its look is animated: the page is complete from the start and nothing waits for it.
 *
 * @param {HTMLElement} picture the page's canvas, already in the page
 * @param {{x: number, y: number}} origin in CSS pixels
 * @param {() => void} done called when the soak is over, or at once when there is none
 */
export function soakPicture(picture, origin, done) {
    if (READING_MODES[shown.mode ?? "off"] === null || !canSoak()) {
        done();
        return;
    }
    const box = picture.getBoundingClientRect();
    // Only the part on screen counts for how far the front has to go.
    setSoakOrigin(picture, origin.x - box.left, origin.y - box.top,
        Math.min(box.width, globalThis.innerWidth - box.left),
        Math.min(box.height, globalThis.innerHeight - box.top));
    picture.classList.add("soaking");
    const end = function () {
        ignoreTouches();
        globalThis.clearTimeout(timer);
        picture.classList.remove("soaking");
        done();
    };
    const ignoreTouches = atFirstTouch(end);
    // A timer and not the end of the animation, which is never told when the animation cannot run.
    const timer = globalThis.setTimeout(end, SOAK_MS);
}
