import { describe, it, expect } from "vitest";
import { joinTextItems } from "./ai.js";

describe("joinTextItems", () => {
    it("joins items with spaces and keeps line ends", () => {
        const items = [
            { str: "Heart", hasEOL: false },
            { str: "failure", hasEOL: true },
            { str: "Causes", hasEOL: false },
            { str: "include", hasEOL: false },
        ];
        expect(joinTextItems(items)).toBe("Heart failure\nCauses include");
    });

    it("ignores items without text and collapses blank lines", () => {
        const items = [
            { str: "A", hasEOL: true },
            { type: "beginMarkedContent" },
            { str: "", hasEOL: true },
            { str: "", hasEOL: true },
            { str: "B", hasEOL: false },
        ];
        expect(joinTextItems(items)).toBe("A\n\nB");
    });

    it("returns an empty string for no items", () => {
        expect(joinTextItems([])).toBe("");
    });
});
