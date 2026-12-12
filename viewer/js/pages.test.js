import { describe, expect, it } from "vitest";
import { anchoredScroll, isFar, mostVisible, renderOrder, visibleRange, zoomTransform } from "./pages.js";

// Ten pages of 100px with 10px between them: page n spans [(n-1)*110, (n-1)*110+100].
const top = (n) => (n - 1) * 110;
const bottom = (n) => top(n) + 100;

describe("visibleRange", () => {
    it("finds the pages that overlap the screen", () => {
        expect(visibleRange(10, top, bottom, 0, 150)).toEqual({ first: 1, last: 2 });
        expect(visibleRange(10, top, bottom, 230, 420)).toEqual({ first: 3, last: 4 });
    });

    it("skips a page that ends exactly at the top of the screen", () => {
        expect(visibleRange(10, top, bottom, 100, 200)).toEqual({ first: 2, last: 2 });
    });

    it("returns null below the last page", () => {
        expect(visibleRange(10, top, bottom, 2000, 2100)).toBeNull();
        expect(visibleRange(0, top, bottom, 0, 100)).toBeNull();
    });
});

describe("mostVisible", () => {
    it("picks the page that fills most of the screen", () => {
        expect(mostVisible({ first: 1, last: 2 }, top, bottom, 60, 160, false)).toBe(2);
        expect(mostVisible({ first: 1, last: 2 }, top, bottom, 20, 120, false)).toBe(1);
    });

    it("picks the last page at the end of the document", () => {
        expect(mostVisible({ first: 9, last: 10 }, top, bottom, 900, 1090, true)).toBe(10);
    });
});

describe("renderOrder", () => {
    it("draws the current page, then the screen, then the neighbours", () => {
        expect(renderOrder({ first: 4, last: 5 }, 5, 10)).toEqual([5, 4, 6, 3]);
    });

    it("stays inside the document", () => {
        expect(renderOrder({ first: 1, last: 1 }, 1, 1)).toEqual([1]);
    });
});

describe("isFar", () => {
    it("keeps pages near the screen", () => {
        expect(isFar(2, { first: 5, last: 6 })).toBe(false);
        expect(isFar(1, { first: 5, last: 6 })).toBe(true);
        expect(isFar(10, { first: 5, last: 6 })).toBe(true);
    });
});

describe("anchoredScroll", () => {
    it("keeps the pinched point under the fingers", () => {
        // A point 25% across and 50% down a page that doubled to 800x1000 at (20, 300).
        const scroll = anchoredScroll({ rx: 0.25, ry: 0.5 }, { left: 20, top: 300, width: 800, height: 1000 }, 100, 200);
        expect(scroll).toEqual({ x: 120, y: 600 });
    });
});

describe("zoomTransform", () => {
    const apply = (t, x, y) => ({ x: t.tx + t.scale * x, y: t.ty + t.scale * y });

    it("keeps the zoom point in place", () => {
        const start = { scale: 1, tx: 0, ty: 0 };
        const zoomed = zoomTransform(start, 2, 100, 300);
        expect(zoomed.scale).toBe(2);
        expect(apply(zoomed, 100, 300)).toEqual({ x: 100, y: 300 });
    });

    it("adds up steps taken about moving points", () => {
        let t = { scale: 1, tx: 0, ty: 0 };
        t = zoomTransform(t, 1.5, 50, 80);
        // The point now shown at (120, 200) stays there through the next step.
        const before = { x: (120 - t.tx) / t.scale, y: (200 - t.ty) / t.scale };
        t = zoomTransform(t, 0.5, 120, 200);
        expect(t.scale).toBeCloseTo(0.75);
        const after = apply(t, before.x, before.y);
        expect(after.x).toBeCloseTo(120);
        expect(after.y).toBeCloseTo(200);
    });
});
