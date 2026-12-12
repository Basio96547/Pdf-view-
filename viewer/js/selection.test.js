import { describe, expect, it } from "vitest";
import { edgeElement, movesStart } from "./selection.js";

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
