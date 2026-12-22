import { readFile } from "node:fs/promises";
import { describe, expect, it } from "vitest";
import { getDocument } from "pdfjs-dist/legacy/build/pdf.mjs";
import { highlightAnnotation, inkAnnotation, saveWithNotes } from "./export.js";

async function open(data) {
    return getDocument({ data, useSystemFonts: false }).promise;
}

describe("exporting notes", () => {
    it("skips empty highlights and strokes", () => {
        expect(highlightAnnotation({ rects: [] }, 0)).toBeNull();
        expect(inkAnnotation({ points: [] }, 0)).toBeNull();
    });

    it("writes highlights and ink that a PDF reader finds again", async () => {
        const source = await readFile("app/src/androidTest/assets/test-multipage.pdf");
        const pdf = await open(new Uint8Array(source));
        const saved = await saveWithNotes(pdf, (page) => ({
            highlights: page === 2 ? [{ color: "green", rects: [[100, 700, 200, 712]] }] : [],
            strokes: page === 1 ? [{ tool: "pen", color: "red", width: 2, points: [50, 50, 80, 90] }] : [],
        }));
        const again = await open(saved);
        const first = await (await again.getPage(1)).getAnnotations();
        const second = await (await again.getPage(2)).getAnnotations();
        expect(first.map((a) => a.subtype)).toContain("Ink");
        expect(second.map((a) => a.subtype)).toContain("Highlight");
        expect(pdf.annotationStorage.size).toBe(0);
    });
});
