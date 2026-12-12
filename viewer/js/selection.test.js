import { describe, expect, it } from "vitest";
import { edgeElement, movesStart, selectionBars } from "./selection.js";

const range = (start, end) => ({
    compareBoundaryPoints: (how, other) => (how === 2 ? end - other.end : start - other.start),
    start,
    end,
});

describe("movesStart", () => {
    it("is false for the first change", () => {
        expect(movesStart(range(1, 5), null)).toBe(false);
    });

    it("is true when only the start moved", () => {
        expect(movesStart(range(0, 5), range(1, 5))).toBe(true);
    });

    it("is false when the end moved", () => {
        expect(movesStart(range(1, 8), range(1, 5))).toBe(false);
    });
});

describe("edgeElement", () => {
    const parent = { nodeType: 1, childNodes: [1], previousSibling: null };
    const text = { nodeType: 3, parentNode: parent };

    it("uses the element around a text node", () => {
        expect(edgeElement({ startContainer: text, endContainer: text, endOffset: 3 }, true)).toBe(parent);
    });

    it("steps back to the previous node when the end touches nothing", () => {
        const before = { nodeType: 1, childNodes: [1], previousSibling: null };
        const node = { nodeType: 1, childNodes: [1], previousSibling: before, parentNode: null };
        expect(edgeElement({ startContainer: node, endContainer: node, endOffset: 0 }, false)).toBe(before);
    });
});

describe("selectionBars", () => {
    it("joins letters and vowel marks of one line into one bar", () => {
        const bars = selectionBars([
            { left: 100, top: 10, right: 110, bottom: 30 },
            { left: 88, top: 12, right: 99, bottom: 30 },
            { left: 90, top: 6, right: 96, bottom: 12 },
            { left: 70, top: 11, right: 87, bottom: 31 },
        ]);
        expect(bars).toEqual([{ left: 69, top: 9, right: 111, bottom: 32 }]);
    });

    it("keeps lines apart and drops page-sized boxes", () => {
        const bars = selectionBars([
            { left: 10, top: 10, right: 90, bottom: 30 },
            { left: 10, top: 50, right: 60, bottom: 70 },
            { left: 0, top: 0, right: 400, bottom: 900 },
        ]);
        expect(bars).toHaveLength(2);
    });
});
