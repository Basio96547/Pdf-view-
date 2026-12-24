import { describe, it, expect } from "vitest";
import {
    direction,
    findSpokenPieces,
    foldPresentationForms,
    piecesFromTextItems,
    readingText,
    rememberSpanPieces,
    rightToLeftLines,
    spanPiece,
} from "./text.js";

/**
 * Pieces drawn from left to right on one line, as a page shows them. A string is a piece six units
 * wide, a number is a gap of that width, and [str, width] sets the width.
 */
function row(parts, { y = 700, height = 12 } = {}) {
    const pieces = [];
    let x = 50;
    for (const part of parts) {
        if (typeof part === "number") {
            x += part;
            continue;
        }
        const [str, width] = Array.isArray(part) ? part : [part, 6];
        pieces.push({ str, x, y, width, height });
        x += width;
    }
    return pieces;
}

const text = (pieces) => readingText(pieces).text;

// A line of Arabic below the line under test, so the page reads from the right.
const arabicLine = () => row(["ﺔ", "ﻴ", "ﺑ", "ﺮ", "ﻌ", "ﻟ", "ﺍ", 4, "ﺔ", "ﻐ", "ﻠ", "ﻟ", "ﺍ", 4, "ﻩ", "ﺬ", "ﻫ"],
    { y: 680 });

describe("foldPresentationForms", () => {
    it("turns shaped forms into plain letters", () => {
        expect(foldPresentationForms("ﺳﻼﻡ")).toBe("سلام");
        expect(foldPresentationForms("ﻋ")).toBe("ع");
    });

    it("keeps marks drawn as shaped forms without the space before them", () => {
        expect(foldPresentationForms("ﹼ")).toBe("ّ");
    });

    it("leaves other text alone", () => {
        expect(foldPresentationForms("سلام Hello ١٢٣")).toBe("سلام Hello ١٢٣");
    });
});

describe("direction", () => {
    it("tells right to left, left to right and neutral text apart", () => {
        expect(direction("سلام")).toBe("R");
        expect(direction("Hello")).toBe("L");
        expect(direction("١٢٣")).toBe("L");
        expect(direction("(، .)")).toBe("N");
    });
});

describe("readingText", () => {
    it("reads an Arabic word drawn letter by letter from the left", () => {
        // On screen "سلام" shows م first from the left, then ا, ل and س.
        expect(text(row(["ﻡ", "ﺎ", "ﻠ", "ﺳ"]))).toBe("سلام");
    });

    it("puts spaces only where the page leaves a gap", () => {
        // "في البيت" drawn from the left: "البيت" then a gap then "في".
        const pieces = row(["ﺖ", "ﻴ", "ﺒ", "ﻟ", "ﺍ", 4, "ﻲ", "ﻓ"]);
        expect(text(pieces)).toBe("في البيت");
    });

    it("keeps Latin words and numbers in their own order inside an Arabic line", () => {
        const pieces = [...row([["Clostridium", 60], 4, ["2024", 24], 4, "ﺍ", "ﺬ", "ﻬ", "ﻓ"]), ...arabicLine()];
        expect(text(pieces)).toBe("فهذا Clostridium 2024\nهذه اللغة العربية");
    });

    it("mirrors brackets drawn on their own in an Arabic line", () => {
        const pieces = [
            ...row(["(", ["Gonorrhoea", 50], ")", 4, "ﻥ", "ﺎ", "ﻠ", "ﻴ", "ﺴ", "ﻟ", "ﺍ"]),
            ...arabicLine(),
        ];
        expect(text(pieces)).toBe("السيلان (Gonorrhoea)\nهذه اللغة العربية");
    });

    it("mirrors brackets that pdf.js turned around inside a right to left piece", () => {
        const pieces = [{ str: "السيلان )Gonorrhoea(", x: 50, y: 700, width: 120, height: 12 }];
        expect(text(pieces)).toBe("السيلان (Gonorrhoea)");
    });

    it("keeps vowel marks with the letter they are drawn on", () => {
        // "وقفةٌ": the mark comes as a piece of its own, after a space, drawn over the ة.
        const pieces = row(["ﺔ", "ﻔ", "ﻗ", "ﻭ"]);
        pieces.push({ str: " ٌ", x: pieces[0].x + 1.5, y: 706, width: 0, height: 12 });
        expect(text(pieces)).toBe("وقفةٌ");
    });

    it("drops the empty spaces pdf.js adds where a mark is drawn back", () => {
        const pieces = row(["ﻦ", ["", 0], ["ﺄ", 6], "ﻟ"]);
        pieces.push({ str: " ", x: pieces[0].x + 2, y: 700, width: 0, height: 12 });
        pieces.push({ str: " ّ", x: pieces[0].x + 1.5, y: 706, width: 0, height: 12 });
        expect(text(pieces)).toBe("لأنّ");
    });

    it("keeps a piece that is one joined shape for several letters", () => {
        // "في" drawn as one shape; pdfjs_patch.js makes pdf.js name it in reading order.
        const pieces = row(["ﻞ", "ﻴ", "ﻠ", "ﺣ", "ﻹ", "ﺍ", 4, ["في", 10], 4, "ﺮ", "ﻈ", "ﻨ", "ﺗ"]);
        expect(text(pieces)).toBe("تنظر في الإحليل");
    });

    it("keeps pieces of letters that do not join, which pdf.js already put in order", () => {
        // "داخل": pdf.js joins ا and د, which are drawn apart, into one piece "دا".
        const pieces = row(["ﻞ", "ﺧ", ["دا", 9], 4, "ﻞ", "ﺑ"]);
        expect(text(pieces)).toBe("بل داخل");
    });

    it("joins the letters of a left to right line and adds spaces at gaps", () => {
        const pieces = row([["Hel", 15], ["lo", 10], 4, ["world", 25]]);
        expect(text(pieces)).toBe("Hello world");
    });

    it("splits lines where the baseline moves", () => {
        const pieces = [...row([["First", 25]]), ...row([["second", 30]], { y: 680 })];
        expect(text(pieces)).toBe("First\nsecond");
    });

    it("puts spaces between pieces without positions and keeps line ends", () => {
        const pieces = [
            { str: "Heart" },
            { str: "failure", eol: true },
            { str: "Causes" },
        ];
        expect(text(pieces)).toBe("Heart failure\nCauses");
    });

    it("leaves out vowel marks without a letter code, which pdf.js names by a sign", () => {
        const pieces = [{ str: "\u064Aوم", x: 60, y: 700, width: 20, height: 12 },
            { str: "^", x: 60, y: 690, width: 0, height: 12 }];
        expect(text(pieces)).toBe("يوم");
    });

    it("keeps words that are in reading order already as they are", () => {
        const line = {};
        const pieces = [
            { str: "دواء ", x: 90, y: 700, width: 20, height: 12, line },
            { str: "(500 ", x: 60, y: 700, width: 20, height: 12, line },
            { str: "mg)", x: 70, y: 700, width: 20, height: 12, line },
            { str: "بعد", x: 90, y: 700, width: 20, height: 12, line: {} },
        ];
        expect(text(pieces)).toBe("دواء (500 mg)\nبعد");
    });

    it("tells which piece every character comes from", () => {
        const { text: joined, sources } = readingText(row([["ab", 10], 4, ["cd", 10]]));
        expect(joined).toBe("ab cd");
        expect(sources).toEqual([0, 0, -1, 1, 1]);
    });
});

describe("rightToLeftLines", () => {
    const oneEach = (str) => str.length;
    const words = (pieces) => rightToLeftLines(pieces, oneEach)
        .map((line) => line.words.map(({ str, x0, x1 }) => [str, Math.round(x0), Math.round(x1)]));

    it("puts a line drawn letter by letter together as words, each over its place", () => {
        expect(words(row(["ﺖ", "ﻴ", "ﺒ", "ﻟ", "ﺍ", 4, "ﻲ", "ﻓ"]))).toEqual([[["في", 84, 96], ["البيت", 50, 80]]]);
    });

    it("splits a piece that holds the end of one word and the start of the next", () => {
        // "بات البيت": pdf.js joins ت, the space and ا.
        const pieces = row(["ﺖ", "ﻴ", "ﺒ", "ﻟ", ["ت ا", 18], "ﺎ", "ﺑ"]);
        expect(words(pieces)).toEqual([[["بات", 86, 104], ["البيت", 50, 80]]]);
    });

    it("places the words of a whole line, English ones from the left", () => {
        // On screen from the left: "دواء" at the right end, then "Beta Two", then "عند".
        const pieces = [{ str: "دواء Beta Two عند", x: 10, y: 700, width: 170, height: 12 }];
        expect(words(pieces)).toEqual([[["دواء", 140, 180], ["Beta", 50, 90], ["Two", 100, 130], ["عند", 10, 40]]]);
    });

    it("leaves lines without right to left text alone", () => {
        const pieces = [...row([["Heart", 25]]), ...arabicLine()];
        const lines = rightToLeftLines(pieces, oneEach);
        expect(lines).toHaveLength(1);
        expect(lines[0].indexes).toEqual(pieces.map((_, i) => i).slice(1));
    });
});

describe("piecesFromTextItems", () => {
    it("measures text drawn sideways along its own line", () => {
        const [first, second] = piecesFromTextItems([
            { str: "A", transform: [0, 12, -12, 0, 300, 40], width: 8, height: 12 },
            { str: "B", transform: [0, 12, -12, 0, 300, 60], width: 8, height: 12 },
        ]);
        expect(second.x - first.x).toBeCloseTo(20);
        expect(second.y - first.y).toBeCloseTo(0);
    });

    it("takes position and size from pdf.js items", () => {
        const items = [
            { str: "A", transform: [12, 0, 0, 12, 40, 700], width: 8, height: 12, hasEOL: true },
            { type: "beginMarkedContent" },
            { str: "B" },
        ];
        expect(piecesFromTextItems(items)).toEqual([
            { str: "A", x: 40, y: 700, width: 8, height: 12, eol: true },
            { str: undefined },
            { str: "B", eol: false },
        ]);
    });
});

describe("spanPiece", () => {
    const fakeSpan = (content) => ({
        textContent: content,
        nextElementSibling: null,
        getBoundingClientRect: () => ({ left: 1, bottom: 2, width: 3, height: 4 }),
    });

    it("places a span where its text item is on the page", () => {
        const spans = [fakeSpan("ﻡ"), fakeSpan("")];
        const items = [
            { type: "beginMarkedContent" },
            { str: "ﻡ", transform: [12, 0, 0, 12, 40, 700], width: 6, height: 12, hasEOL: false },
            { str: "", transform: [12, 0, 0, 12, 46, 700], width: 0, height: 12, hasEOL: true },
        ];
        rememberSpanPieces(spans, items);
        expect(spanPiece(spans[0])).toEqual({ str: "ﻡ", x: 40, y: 700, width: 6, height: 12, eol: false });
        expect(spanPiece(spans[1], "")).toEqual({ str: "", x: 46, y: 700, width: 0, height: 12, eol: true });
    });

    it("falls back to the span's box on screen", () => {
        expect(spanPiece(fakeSpan("A"), "")).toEqual({ str: "", x: 1, y: 2, width: 3, height: 4, eol: false });
    });
});

describe("findSpokenPieces", () => {
    it("finds the pieces of an Arabic sentence drawn letter by letter", () => {
        const pieces = row(["ﺖ", "ﻴ", "ﺒ", "ﻟ", "ﺍ", 4, "ﻲ", "ﻓ", 4, "ﺎ", "ﻧ", "ﺃ"]);
        expect(findSpokenPieces(pieces, "في البيت")).toEqual([0, 1, 2, 3, 4, 5, 6]);
    });

    it("finds the pieces of a sentence across line breaks", () => {
        const pieces = [
            { str: "Inflammation is a", eol: true },
            { str: "defensive response.", eol: true },
            { str: "It has five", eol: true },
            { str: "signs." },
        ];
        expect(findSpokenPieces(pieces, "inflammation is a defensive   response.")).toEqual([0, 1]);
        expect(findSpokenPieces(pieces, "It has five signs.")).toEqual([2, 3]);
    });

    it("finds Arabic sentences in pieces of whole words", () => {
        const pieces = [{ str: "الالتهاب استجابة", eol: true }, { str: "دفاعية للأنسجة." }];
        expect(findSpokenPieces(pieces, "الالتهاب استجابة دفاعية للأنسجة.")).toEqual([0, 1]);
    });

    it("ignores differences in spaces", () => {
        const pieces = row([["Heart", 25], 4, ["failure", 35], 4, ["causes", 30]]);
        expect(findSpokenPieces(pieces, "Heart  failure")).toEqual([0, 1]);
    });

    it("returns nothing when the sentence is not on the page", () => {
        expect(findSpokenPieces(row([["Heart", 25]]), "Lungs")).toEqual([]);
        expect(findSpokenPieces(row([["Heart", 25]]), "  ")).toEqual([]);
    });
});
