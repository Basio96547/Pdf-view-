import { describe, it, expect } from "vitest";
import { typicalXHeight } from "./textsize.js";

const item = (str, size, turned = false) => ({
    str,
    transform: turned ? [0, size, -size, 0, 0, 0] : [size, 0, 0, size, 0, 0],
});
const body = "Beta blockers are used to treat high blood pressure. ".repeat(3);

describe("typicalXHeight", () => {
    it("follows the size most letters are set in", () => {
        const items = [item("A long heading for the page", 24), item(body, 10), item(body, 10), item("a footnote", 6)];
        expect(typicalXHeight(items)).toBeCloseTo(4.8, 6);
    });

    it("reads the size of turned text", () => {
        expect(typicalXHeight([item(body, 12, true)])).toBeCloseTo(5.76, 6);
    });

    it("is 0 for scans and pages with next to no text", () => {
        expect(typicalXHeight([])).toBe(0);
        expect(typicalXHeight([item("12", 9), item("   ", 40), item("", 40)])).toBe(0);
        expect(typicalXHeight([{ type: "beginMarkedContent" }])).toBe(0);
        expect(typicalXHeight([item(body, 0)])).toBe(0);
    });
});
