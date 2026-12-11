import { describe, it, expect } from "vitest";
import {
    DEFAULT_READING_MODE,
    READING_MODES,
    generateGrainPixels,
    normalizeReadingMode,
} from "./paper.js";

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

describe("generateGrainPixels", () => {
    it("returns RGBA data for the requested size", () => {
        expect(generateGrainPixels(16).length).toBe(16 * 16 * 4);
    });

    it("is deterministic for the same seed and differs between seeds", () => {
        const a = generateGrainPixels(32, 1);
        const b = generateGrainPixels(32, 1);
        const c = generateGrainPixels(32, 2);
        expect(Array.from(a)).toEqual(Array.from(b));
        expect(Array.from(a)).not.toEqual(Array.from(c));
    });

    it("stays faint so that text remains readable", () => {
        const pixels = generateGrainPixels(64);
        let maxAlpha = 0;
        for (let i = 3; i < pixels.length; i += 4) {
            maxAlpha = Math.max(maxAlpha, pixels[i]);
        }
        expect(maxAlpha).toBeGreaterThan(0);
        expect(maxAlpha).toBeLessThan(90);
    });

    it("produces no grain at zero strength", () => {
        const pixels = generateGrainPixels(32, 1, 0);
        for (let i = 3; i < pixels.length; i += 4) {
            expect(pixels[i]).toBe(0);
        }
    });
});
