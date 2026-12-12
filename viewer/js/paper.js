// Paper reading mode.
//
// PDF pages are rendered with a pure white background. In paper mode each page picture is blended
// with `mix-blend-mode: multiply` over the page's own tinted background that carries a subtle
// paper grain, so white becomes a warm, easy on the eyes paper tone while black text stays black,
// and the grain stays fixed to the page as it scrolls.

export const DEFAULT_READING_MODE = "paper";

export const READING_MODES = {
    // Light cream paper, comfortable for daytime reading.
    paper: { color: "#f1e8d2", grain: 1 },
    // Darker, more yellow paper for dim rooms and night reading.
    warm: { color: "#e2d0a6", grain: 1 },
    // Original pdf.js rendering, no tint or texture.
    off: null,
};

const GRAIN_TILE_SIZE = 192;
const GRAIN_SEED = 0x5eed1234;

export function normalizeReadingMode(mode) {
    return Object.hasOwn(READING_MODES, mode) ? mode : DEFAULT_READING_MODE;
}

// Small deterministic PRNG, so the paper looks the same every time.
function mulberry32(seed) {
    let state = seed >>> 0;
    return function () {
        state = (state + 0x6D2B79F5) >>> 0;
        let t = state;
        t = Math.imul(t ^ (t >>> 15), t | 1);
        t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
        return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
}

/**
 * Generates RGBA pixels of a seamless paper grain tile: translucent brown specks of varying
 * strength plus a few slightly darker fibres.
 *
 * @param {number} size tile edge length in pixels
 * @param {number} seed PRNG seed
 * @param {number} strength 0 disables the grain, 1 is the default strength
 * @returns {Uint8ClampedArray}
 */
export function generateGrainPixels(size, seed = GRAIN_SEED, strength = 1) {
    const random = mulberry32(seed);
    const pixels = new Uint8ClampedArray(size * size * 4);

    for (let i = 0; i < size * size; i++) {
        const noise = random();
        // Most pixels carry a very faint speck, a few are noticeably darker.
        const alpha = (noise * noise * 26 + (noise > 0.985 ? 14 : 0)) * strength;
        pixels[i * 4] = 92;
        pixels[i * 4 + 1] = 70;
        pixels[i * 4 + 2] = 40;
        pixels[i * 4 + 3] = Math.round(alpha);
    }

    // Fibres wrap around the tile edges so repeated tiles stay seamless.
    const fibreCount = Math.round(size / 3);
    for (let f = 0; f < fibreCount; f++) {
        const startX = Math.floor(random() * size);
        const startY = Math.floor(random() * size);
        const angle = random() * Math.PI;
        const length = 4 + Math.floor(random() * 9);
        const alpha = (8 + random() * 10) * strength;
        for (let step = 0; step < length; step++) {
            const x = (startX + Math.round(Math.cos(angle) * step) + size) % size;
            const y = (startY + Math.round(Math.sin(angle) * step) + size) % size;
            const index = (y * size + x) * 4 + 3;
            pixels[index] = Math.min(255, pixels[index] + Math.round(alpha));
        }
    }

    return pixels;
}

let grainDataUrl = null;

function getGrainDataUrl() {
    if (grainDataUrl === null) {
        const tile = document.createElement("canvas");
        tile.width = GRAIN_TILE_SIZE;
        tile.height = GRAIN_TILE_SIZE;
        const context = tile.getContext("2d");
        const image = context.createImageData(GRAIN_TILE_SIZE, GRAIN_TILE_SIZE);
        image.data.set(generateGrainPixels(GRAIN_TILE_SIZE));
        context.putImageData(image, 0, 0);
        grainDataUrl = tile.toDataURL("image/png");
    }
    return grainDataUrl;
}

/**
 * Applies a reading mode to the viewer. Unknown modes fall back to the default mode.
 *
 * @param {string} mode one of the keys of READING_MODES
 * @returns {string} the mode that was applied
 */
export function applyReadingMode(mode) {
    const applied = normalizeReadingMode(mode);
    const config = READING_MODES[applied];
    const root = document.documentElement;
    const body = document.body;

    // The paper colour and grain are painted on each page (see .page in main.css), so they move
    // with the page; around the pages the same paper shows a little darker.
    if (config === null) {
        root.classList.remove("reading-paper");
        root.style.removeProperty("--paper-color");
        root.style.removeProperty("--paper-grain");
        body.style.removeProperty("background-color");
    } else {
        root.classList.add("reading-paper");
        root.style.setProperty("--paper-color", config.color);
        root.style.setProperty("--paper-grain", config.grain > 0 ? `url("${getGrainDataUrl()}")` : "none");
        body.style.backgroundColor = `color-mix(in srgb, ${config.color}, #000 14%)`;
    }
    body.style.removeProperty("background-image");
    return applied;
}
