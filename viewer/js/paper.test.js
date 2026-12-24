import { describe, it, expect } from "vitest";
import {
    DEFAULT_READING_MODE,
    DEFAULT_TEXTURE,
    GRAIN_SIZE,
    MAX_TEXTURE,
    READING_MODES,
    cloudPixels,
    grainCssSize,
    grainPixels,
    normalizeReadingMode,
    normalizeTexture,
    paperRelief,
    soakRadius,
    underlay,
    wetFibrePixels,
} from "./paper.js";

const PAPERS = Object.entries(READING_MODES).filter(([, paper]) => paper !== null);
const relief = paperRelief();

function luminance(color) {
    const [r, g, b] = color.map((value) => {
        const v = value / 255;
        return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function contrast(light, dark) {
    return (luminance(light) + 0.05) / (luminance(dark) + 0.05);
}

/** What the screen shows for picture value [p] (0-255) over [under]: multiply, then screen with ink. */
function blend(p, under, ink) {
    return 255 - (255 - p * under / 255) * (255 - ink) / 255;
}

/** The finished white page: grain, clouds stretched over it, and the ink layer. */
function finishedPage(mode, texture) {
    const { ink } = READING_MODES[mode];
    const grain = grainPixels(mode, texture, relief);
    const clouds = cloudPixels(texture);
    const cloudSide = Math.sqrt(clouds.length / 4);
    const values = [];
    for (let i = 0; i < relief.length; i++) {
        // One whole cloud picture over the tile is enough to count its share.
        const x = Math.floor(i % GRAIN_SIZE / GRAIN_SIZE * cloudSide);
        const y = Math.floor(Math.floor(i / GRAIN_SIZE) / GRAIN_SIZE * cloudSide);
        const shade = 1 - clouds[(y * cloudSide + x) * 4 + 3] / 255;
        values.push(blend(255, grain[i * 4 + 1] * shade, ink[1]));
    }
    return values;
}

function meanAndRms(values) {
    const mean = values.reduce((sum, value) => sum + value, 0) / values.length;
    const squares = values.reduce((sum, value) => sum + (value - mean) ** 2, 0);
    return { mean, rms: Math.sqrt(squares / values.length) / mean };
}

describe("normalizeReadingMode", () => {
    it("keeps known modes", () => {
        for (const mode of Object.keys(READING_MODES)) {
            expect(normalizeReadingMode(mode)).toBe(mode);
        }
    });

    it("falls back to the default mode for unknown input", () => {
        expect(normalizeReadingMode("nope")).toBe(DEFAULT_READING_MODE);
        expect(normalizeReadingMode(undefined)).toBe(DEFAULT_READING_MODE);
        expect(normalizeReadingMode(null)).toBe(DEFAULT_READING_MODE);
        expect(normalizeReadingMode("toString")).toBe(DEFAULT_READING_MODE);
    });
});

describe("normalizeTexture", () => {
    it("keeps strengths from smooth to the strongest", () => {
        expect(normalizeTexture(0)).toBe(0);
        expect(normalizeTexture(0.5)).toBe(0.5);
        expect(normalizeTexture(5)).toBe(MAX_TEXTURE);
        expect(normalizeTexture(-1)).toBe(0);
    });

    it("falls back to the default for anything that is not a number", () => {
        for (const value of [undefined, null, NaN, "1", Infinity]) {
            expect(normalizeTexture(value)).toBe(DEFAULT_TEXTURE);
        }
    });
});

describe("the mix of picture and paper", () => {
    it("turns white into the sheet, black into the ink and grey into their mean", () => {
        for (const [, paper] of PAPERS) {
            const under = underlay(paper);
            for (let c = 0; c < 3; c++) {
                expect(blend(255, under[c], paper.ink[c])).toBeCloseTo(paper.sheet[c], 6);
                expect(blend(0, under[c], paper.ink[c])).toBeCloseTo(paper.ink[c], 6);
                expect(blend(127.5, under[c], paper.ink[c])).toBeCloseTo((paper.sheet[c] + paper.ink[c]) / 2, 6);
            }
        }
    });

    it("keeps text clearly readable", () => {
        expect(contrast(READING_MODES.paper.sheet, READING_MODES.paper.ink)).toBeCloseTo(12.6, 1);
        expect(contrast(READING_MODES.warm.sheet, READING_MODES.warm.ink)).toBeGreaterThan(7);
    });

    it("is darker and warmer for the night", () => {
        const { paper, warm } = READING_MODES;
        expect(luminance(warm.sheet)).toBeLessThan(luminance(paper.sheet) * 0.8);
        expect(warm.sheet[2] / warm.sheet[0]).toBeLessThan(paper.sheet[2] / paper.sheet[0]);
    });
});

describe("the paper tile", () => {
    it("covers one screen pixel with one texel", () => {
        for (const ratio of [1, 2.625, 2.8125, 3, 3.5]) {
            expect(grainCssSize(ratio) * ratio).toBeCloseTo(GRAIN_SIZE, 9);
        }
        expect(grainCssSize(undefined)).toBe(GRAIN_SIZE);
    });

    it("looks the same every time and differs between seeds", () => {
        expect(paperRelief(64, 1)).toEqual(paperRelief(64, 1));
        expect(paperRelief(64, 1)).not.toEqual(paperRelief(64, 2));
    });

    it("has no seam", () => {
        // Neighbours across the edge differ as much as neighbours anywhere else.
        const size = GRAIN_SIZE;
        const step = (a, b) => Math.abs(relief[a] - relief[b]);
        let inside = 0;
        let across = 0;
        let down = 0;
        for (let i = 0; i < size; i++) {
            inside += (step(i * size + 200, i * size + 201) + step(300 * size + i, 301 * size + i)) / 2;
            across += step(i * size + size - 1, i * size);
            down += step((size - 1) * size + i, i);
        }
        expect(across / inside).toBeGreaterThan(0.8);
        expect(across / inside).toBeLessThan(1.25);
        expect(down / inside).toBeGreaterThan(0.8);
        expect(down / inside).toBeLessThan(1.25);
    });

    it("stays fine and faint: 1.6% RMS, never 2%, around the colour of the sheet", () => {
        for (const [mode, paper] of PAPERS) {
            const normal = meanAndRms(finishedPage(mode, 1));
            expect(normal.mean).toBeCloseTo(paper.sheet[1], 0);
            expect(normal.rms).toBeGreaterThan(0.015);
            expect(normal.rms).toBeLessThan(0.018);
            expect(meanAndRms(finishedPage(mode, 99)).rms).toBeLessThan(0.02);
        }
    });

    it("is flat at texture 0", () => {
        const pixels = grainPixels("paper", 0, relief);
        const flat = underlay(READING_MODES.paper).map(Math.round);
        for (let i = 0; i < pixels.length; i += 4 * 997) {
            expect(Array.from(pixels.subarray(i, i + 4))).toEqual([...flat, 255]);
        }
        expect(cloudPixels(0).every((value) => value === 0)).toBe(true);
    });
});

describe("the soak", () => {
    it("reaches the farthest corner", () => {
        expect(soakRadius(0, 0, 300, 400)).toBe(500);
        expect(soakRadius(300, 0, 300, 400)).toBe(500);
        expect(soakRadius(150, 200, 300, 400)).toBe(250);
    });

    it("has wet and dry patches at its front", () => {
        const pixels = wetFibrePixels();
        let wet = 0;
        let dry = 0;
        for (let i = 3; i < pixels.length; i += 4) {
            wet += pixels[i] > 128;
            dry += pixels[i] === 0;
        }
        const count = pixels.length / 4;
        expect(wet / count).toBeGreaterThan(0.1);
        expect(dry / count).toBeGreaterThan(0.2);
    });
});
