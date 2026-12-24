// Puts the Arabic lines of a pdf.js text layer into reading order.
//
// pdf.js lays one span over the page for each piece of text, in the order the PDF draws them. Many
// Arabic PDFs draw a line letter by letter from the left, so its spans run against the reading
// order: a long press took a single letter, and a selection dragged from the right end of a line
// covered the wrong words or nothing. Here each such line becomes one span per word, in reading
// order, each over its place on the page.

import { direction, isStray, piecesFromTextItems, rememberSpanPiece, rightToLeftLines } from "./text.js";

/**
 * @param {HTMLElement[]} divs the layer's textDivs, one for each text item, in order
 * @param {object[]} items pdf.js text content items
 * @param {{pageWidth: number, pageHeight: number}} page size of the page in PDF units
 * @param {(text: string, family: string) => number} measure width of [text] at a font size of 1
 */
export function arrangeRightToLeftLines(divs, items, page, measure) {
    const texts = items.filter((item) => typeof item.str === "string");
    if (texts.some((item) => item.dir === "ttb")) {
        return;
    }
    // pdf.js stops adding spans on pages with a huge number of pieces.
    const pieces = piecesFromTextItems(texts).slice(0, divs.length);
    pieces.forEach((piece, index) => {
        if (isStray(piece)) {
            divs[index].remove();
        }
    });
    const width = (text, index) => measure(text, divs[index]?.style.fontFamily ?? "sans-serif");
    for (const { indexes, words } of rightToLeftLines(pieces, width)) {
        const attached = indexes.map((index) => divs[index]).filter((div) => div.parentNode !== null);
        if (attached.length === 0 || words.length === 0) {
            continue;
        }
        const line = {};
        const spans = words.map((word, i) => wordSpan(word, words[i + 1], line, {
            div: divs[word.index], item: texts[word.index], piece: pieces[word.index], page, width,
        }));
        if (attached[attached.length - 1].nextElementSibling?.tagName !== "BR") {
            // Copied lines are kept apart by a line break.
            spans.push(document.createElement("br"));
        }
        attached[0].before(...spans);
        for (const div of attached) {
            div.remove();
        }
    }
}

/** The span of [word]; it reaches to the [next] word of its [line], so there are no gaps between them. */
function wordSpan(word, next, line, { div, item, piece, page, width }) {
    const height = piece.height || 10;
    let space = 0;
    let toLeft = direction(word.str) === "R";
    if (next !== undefined) {
        toLeft = next.x0 + next.x1 < word.x0 + word.x1;
        const gap = toLeft ? word.x0 - next.x1 : next.x0 - word.x1;
        // A wide gap is not a space but the way to another column.
        space = gap > 0 && gap < 2 * height ? gap : 0.25 * height;
    }
    const str = next === undefined ? word.str : word.str + " ";
    const x = toLeft ? word.x0 - space : word.x0;

    const span = div.cloneNode(false);
    span.textContent = str;
    // The space is drawn on the side of the next word.
    span.dir = toLeft ? "rtl" : "ltr";
    span.style.unicodeBidi = "isolate";
    const angle = Math.atan2(item.transform[1], item.transform[0]);
    const moved = x - piece.x;
    span.style.left = `${parseFloat(div.style.left) + 100 * moved * Math.cos(angle) / page.pageWidth}%`;
    span.style.top = `${parseFloat(div.style.top) - 100 * moved * Math.sin(angle) / page.pageHeight}%`;
    const natural = width(word.str, word.index) * height;
    const scale = natural > 0 && word.x1 > word.x0 ? (word.x1 - word.x0) / natural : 1;
    span.style.setProperty("--scale-x", String(scale));
    if (space > 0) {
        span.style.wordSpacing = `${space / scale / height - width(" ", word.index)}em`;
    }
    rememberSpanPiece(span, { str, x, y: piece.y, width: word.x1 - word.x0 + space, height, line });
    return span;
}
