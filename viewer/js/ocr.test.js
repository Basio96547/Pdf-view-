import { describe, expect, it } from "vitest";
import { dropCoveredLines, intersectionArea, parseOcrLines } from "./ocr.js";

describe("intersectionArea", () => {
    it("measures overlapping rectangles", () => {
        const a = { left: 0, top: 0, right: 2, bottom: 2 };
        const b = { left: 1, top: 1, right: 3, bottom: 3 };
        expect(intersectionArea(a, b)).toBe(1);
    });

    it("is zero for rectangles that only touch", () => {
        const a = { left: 0, top: 0, right: 1, bottom: 1 };
        const b = { left: 1, top: 0, right: 2, bottom: 1 };
        expect(intersectionArea(a, b)).toBe(0);
    });
});

describe("dropCoveredLines", () => {
    const pictureLine = { text: "in picture", x: 0.1, y: 0.6, w: 0.3, h: 0.05 };
    const textLine = { text: "already text", x: 0.1, y: 0.1, w: 0.4, h: 0.05 };
    const pdfText = [{ left: 0.1, top: 0.1, right: 0.5, bottom: 0.15 }];

    it("keeps lines inside pictures and drops lines over existing text", () => {
        expect(dropCoveredLines([pictureLine, textLine], pdfText)).toEqual([pictureLine]);
    });

    it("keeps everything when the page has no text layer", () => {
        expect(dropCoveredLines([pictureLine, textLine], [])).toEqual([pictureLine, textLine]);
    });
});

describe("parseOcrLines", () => {
    it("keeps valid lines only", () => {
        const good = { text: "مرحبا", x: 0.2, y: 0.3, w: 0.1, h: 0.02 };
        const lines = parseOcrLines([
            good,
            { text: "  ", x: 0, y: 0, w: 0.1, h: 0.1 },
            { text: "outside", x: 1.5, y: 0, w: 0.1, h: 0.1 },
            { text: "flat", x: 0, y: 0, w: 0, h: 0.1 },
            null,
        ]);
        expect(lines).toEqual([good]);
    });

    it("rejects non-arrays", () => {
        expect(parseOcrLines({ text: "x" })).toEqual([]);
        expect(parseOcrLines("[]")).toEqual([]);
    });
});
