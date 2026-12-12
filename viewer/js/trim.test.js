import { describe, expect, it } from "vitest";
import { contentBounds, cropViewBox } from "./trim.js";

function page(width, height, ink) {
    const data = new Uint8ClampedArray(width * height * 4).fill(255);
    for (const [x0, y0, x1, y1] of ink) {
        for (let y = y0; y < y1; y++) {
            for (let x = x0; x < x1; x++) {
                const o = (y * width + x) * 4;
                data[o] = data[o + 1] = data[o + 2] = 0;
            }
        }
    }
    return data;
}

describe("contentBounds", () => {
    it("finds the printed block", () => {
        expect(contentBounds(page(100, 200, [[20, 30, 80, 150]]), 100, 200))
            .toEqual({ left: 20, top: 30, right: 80, bottom: 150 });
    });

    it("ignores a stray speck", () => {
        expect(contentBounds(page(100, 200, [[20, 30, 80, 150], [2, 195, 3, 196]]), 100, 200))
            .toEqual({ left: 20, top: 30, right: 80, bottom: 150 });
    });

    it("returns null for a blank page", () => {
        expect(contentBounds(page(50, 50, []), 50, 50)).toBeNull();
    });
});

describe("cropViewBox", () => {
    it("maps pixels to PDF units with a small margin (y up)", () => {
        // 2 px per unit, page 0..100 x 0..200
        const box = cropViewBox([0, 0, 100, 200], { left: 40, top: 60, right: 160, bottom: 300 }, 2, 0);
        expect(box).toEqual([20, 50, 80, 170]);
    });

    it("keeps the full page when there is almost no margin", () => {
        expect(cropViewBox([0, 0, 100, 200], { left: 1, top: 1, right: 199, bottom: 399 }, 2)).toBeNull();
    });
});
