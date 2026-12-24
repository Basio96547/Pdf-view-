import { describe, expect, it } from "vitest";
import {
    createInkHistory,
    mergeLineRects,
    pdfRectToCss,
    selectionToPdfRects,
    strokeHits,
    thinPoints,
} from "./marks.js";

describe("mergeLineRects", () => {
    it("joins boxes on one line and keeps lines apart", () => {
        const merged = mergeLineRects([
            { left: 50, top: 10, right: 90, bottom: 22 },
            { left: 10, top: 11, right: 48, bottom: 22 },
            { left: 10, top: 30, right: 70, bottom: 42 },
        ]);
        expect(merged).toEqual([
            { left: 10, top: 10, right: 90, bottom: 22 },
            { left: 10, top: 30, right: 70, bottom: 42 },
        ]);
    });

    it("keeps the two parts of a selection apart when what lies between is not selected", () => {
        const boxes = [
            { left: 10, top: 10, right: 60, bottom: 22 },
            { left: 200, top: 10, right: 260, bottom: 22 },
        ];
        expect(mergeLineRects(boxes)).toEqual(boxes);
    });
});

describe("selectionToPdfRects", () => {
    it("converts screen boxes relative to the page into PDF units", () => {
        // A page shown at scale 2 with the PDF origin at the bottom (height 100 units).
        const toPdf = (x, y) => [x / 2, 100 - y / 2];
        const rects = selectionToPdfRects(
            [{ left: 120, top: 220, right: 160, bottom: 240 }, { left: 0, top: 0, right: 0.2, bottom: 5 }],
            { left: 100, top: 200 },
            toPdf
        );
        expect(rects).toEqual([[10, 80, 30, 90]]);
    });
});

describe("pdfRectToCss", () => {
    it("normalises flipped corners", () => {
        expect(pdfRectToCss([0, 0, 1, 1], () => [40, 80, 10, 20])).toEqual({ left: 10, top: 20, width: 30, height: 60 });
    });
});

describe("strokeHits", () => {
    it("detects points near a segment", () => {
        expect(strokeHits([0, 0, 10, 0], 5, 2, 3)).toBe(true);
        expect(strokeHits([0, 0, 10, 0], 5, 4, 3)).toBe(false);
        expect(strokeHits([3, 3], 4, 4, 2)).toBe(true);
    });
});

describe("thinPoints", () => {
    it("drops points that are too close but keeps the last one", () => {
        expect(thinPoints([0, 0, 0.1, 0, 0.2, 0, 5, 0, 5.1, 0], 1)).toEqual([0, 0, 5, 0, 5.1, 0]);
    });
});


describe("ink history", () => {
    it("takes back the latest change, on whichever page it was", () => {
        const history = createInkHistory();
        history.record(2, []);
        history.record(1, ["a"]);
        expect(history.take()).toEqual({ page: 1, strokes: ["a"] });
        expect(history.take()).toEqual({ page: 2, strokes: [] });
        expect(history.take()).toBeNull();
    });

    it("keeps a copy of the strokes and only the newest changes", () => {
        const history = createInkHistory(1);
        const strokes = ["a"];
        history.record(1, ["old"]);
        history.record(3, strokes);
        strokes.push("b");
        expect(history.take()).toEqual({ page: 3, strokes: ["a"] });
        expect(history.take()).toBeNull();
    });
});
