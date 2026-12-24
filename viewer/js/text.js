// Readable text from the pieces of a PDF page, in reading order.
//
// Many PDFs, among them Arabic PDFs printed from a browser, draw every letter on its own, from left
// to right as it appears on screen, and name it by its shaped form (U+FExx "initial", "final"...)
// rather than by the letter. pdf.js hands such a page over as one piece per letter, so its text came
// out reversed, split into single letters with spaces between them, and in codes that voices spell
// out letter by letter. This puts the lines back together: pieces are ordered by position, right to
// left runs are turned into reading order (left to right words, such as Latin names and numbers,
// keep theirs), vowel marks stay with their letter, shaped forms become plain letters, and spaces
// are only added where the page leaves a gap.

const RTL_LETTER = /[\p{Script=Arabic}\p{Script=Hebrew}\p{Script=Syriac}\p{Script=Thaana}\p{Script=Nko}]/u;
const LTR_LETTER = /\p{L}/u;
const DIGIT = /\p{Nd}/u;
const MARK = /\p{M}/u;
const ONLY_MARKS = /^\p{M}+$/u;
// pdf.js puts a space before a mark that is drawn back over the letter before it.
const MARK_PIECE = /^\s*(\p{M}+)\s*$/u;
const PRESENTATION_FORM = /[ﭐ-﷿ﹰ-﻾]/gu;
const MIRRORED = {
    "(": ")", ")": "(", "[": "]", "]": "[", "{": "}", "}": "{",
    "<": ">", ">": "<", "«": "»", "»": "«", "‹": "›", "›": "‹",
};

/**
 * @typedef {object} Piece
 * @property {string} str
 * @property {number} [x] left edge
 * @property {number} [y] baseline (or any edge, as long as all pieces use the same)
 * @property {number} [width]
 * @property {number} [height] about the font size
 * @property {boolean} [eol] a line ends after this piece
 * @property {object} [line] set on words that are in reading order already (see textlayer.js): the
 *   line they belong to
 */

/** Plain letters for Arabic shaped forms: "ﻋ" becomes "ع", "ﻻ" becomes "لا". */
export function foldPresentationForms(text) {
    return text.replace(PRESENTATION_FORM, (c) => {
        const plain = c.normalize("NFKC").replace(/^[\sـ]+/u, "");
        return plain === "" ? c : plain;
    });
}

/** "R" for text with right to left letters, "L" for left to right letters or digits, "N" for neither. */
export function direction(text) {
    let ltr = false;
    for (const c of text) {
        if (DIGIT.test(c)) {
            // Digits run left to right, also inside Arabic text.
            ltr = true;
        } else if (RTL_LETTER.test(c) && !MARK.test(c)) {
            return "R";
        } else if (LTR_LETTER.test(c)) {
            ltr = true;
        }
    }
    return ltr ? "L" : "N";
}

/**
 * Whether [piece] is not text at all. Some programs (LibreOffice) give vowel marks no letter code,
 * and pdf.js then names them by a sign such as "^", drawn without any width.
 */
export function isStray(piece) {
    return piece.width === 0 && /^[!-~]$/u.test(piece.str ?? "");
}

/** Pieces grouped into lines: a line ends after a piece marked [eol], or where the baseline moves. */
function splitLines(pieces) {
    const lines = [];
    let line = [];
    let baseline = null;
    pieces.forEach((piece, index) => {
        if (typeof piece.str !== "string") {
            return;
        }
        if (line.length > 0 && line[line.length - 1].piece.line !== piece.line) {
            lines.push(line);
            line = [];
            baseline = null;
        }
        if (piece.str !== "" && !isStray(piece)) {
            // Marks are drawn above or below the line; they do not start another one.
            const marks = MARK_PIECE.test(foldPresentationForms(piece.str));
            if (line.length > 0 && baseline !== null && !marks && Number.isFinite(piece.y) &&
                Math.abs(piece.y - baseline.y) > 0.8 * Math.max(baseline.height, piece.height || 0)) {
                lines.push(line);
                line = [];
                baseline = null;
            }
            line.push({ piece, index });
            if (baseline === null && !marks && Number.isFinite(piece.y)) {
                baseline = { y: piece.y, height: piece.height || 0 };
            }
        }
        if (piece.eol) {
            lines.push(line);
            line = [];
            baseline = null;
        }
    });
    if (line.length > 0) {
        lines.push(line);
    }
    return lines;
}

/**
 * pdf.js turns right to left text around without mirroring its brackets, so "(Gonorrhoea)" on an
 * Arabic line comes out as ")Gonorrhoea(". This mirrors the brackets pdf.js turned: those that are
 * not inside left to right text.
 */
function mirrorTurnedBrackets(text) {
    const chars = Array.from(text);
    if (!chars.some((c) => c in MIRRORED)) {
        return text;
    }
    const strong = (c) => {
        if (RTL_LETTER.test(c) && !MARK.test(c)) {
            return "R";
        }
        return LTR_LETTER.test(c) || /[0-9]/u.test(c) ? "L" : null;
    };
    const rtl = chars.filter((c) => strong(c) === "R").length;
    // Like pdf.js: text that is mostly left to right starts and ends left to right.
    const edge = rtl / chars.length < 0.3 && chars.length > 4 ? "L" : "R";
    const side = (from, step) => {
        for (let k = from; k >= 0 && k < chars.length; k += step) {
            const found = strong(chars[k]);
            if (found !== null) {
                return found;
            }
        }
        return edge;
    };
    return chars.map((c, i) => (c in MIRRORED && (side(i - 1, -1) === "R" || side(i + 1, 1) === "R")
        ? MIRRORED[c] : c)).join("");
}

function unitOf({ piece, index }) {
    let str = foldPresentationForms(piece.str);
    const mark = MARK_PIECE.exec(str);
    if (mark !== null) {
        str = mark[1];
    }
    if (direction(str) === "R") {
        str = mirrorTurnedBrackets(str);
    }
    return {
        str,
        raw: piece.str,
        src: new Array(str.length).fill(index),
        x: piece.x,
        width: piece.width,
        height: piece.height || 0,
    };
}

function spaceUnit() {
    return { str: " ", src: [-1], dir: "N" };
}

/** How far apart two pieces must be to have a space between them. */
function gapFor(a, b) {
    return 0.25 * (Math.max(a.height, b.height) || 10);
}

function needsSpace(a, b, gap) {
    return gap && !/\s$/u.test(a.str) && !/^\s/u.test(b.str);
}

/**
 * Vowel marks drawn as pieces of their own join the letter they sit on: the letter over which the
 * mark is drawn, and of two such letters the one whose start the mark is drawn from (marks are
 * placed from their letter's origin, so one on the edge between two letters belongs to the letter
 * that starts there).
 */
function glueMarks(units) {
    const bases = units.filter((u) => !ONLY_MARKS.test(u.str) && !/^\s*$/u.test(u.str));
    const out = [];
    for (const unit of units) {
        if (!ONLY_MARKS.test(unit.str) || bases.length === 0) {
            out.push(unit);
            continue;
        }
        const center = unit.x + unit.width / 2;
        let best = null;
        let bestDistance = Infinity;
        for (const base of bases) {
            const inside = center >= base.x - 1 && center <= base.x + base.width + 1;
            const distance = Math.abs(unit.x - base.x);
            if ((inside || distance < base.height) && distance < bestDistance) {
                best = base;
                bestDistance = distance;
            }
        }
        if (best === null) {
            out.push(unit);
        } else {
            best.str += unit.str;
            best.src.push(...unit.src);
        }
    }
    return out;
}

/** A line whose pieces have no positions: in the given order, with a space between pieces. */
function plainLine(units) {
    const out = [];
    units.forEach((unit, i) => {
        if (i > 0) {
            out.push(spaceUnit());
        }
        out.push(unit);
    });
    return out;
}

/** A left to right line: in the given order, with spaces where the page leaves a gap. */
function ltrLine(units) {
    const out = [];
    units.forEach((unit, i) => {
        if (i > 0) {
            const previous = units[i - 1];
            const gap = unit.x - (previous.x + previous.width);
            const limit = gapFor(previous, unit);
            // A jump back to the left starts another stretch of text.
            if (needsSpace(previous, unit, gap > limit || unit.x < previous.x - limit)) {
                out.push(spaceUnit());
            }
        }
        out.push(unit);
    });
    return out;
}

/** Text of a neutral piece (spaces, punctuation) read in the other direction. */
function turned(unit) {
    const chars = Array.from(unit.str).reverse().map((c) => MIRRORED[c] ?? c);
    return { ...unit, str: chars.join(""), src: unit.src.slice().reverse() };
}

/**
 * Turns runs of [flip] direction around, from screen order into reading order. A run is a stretch
 * of pieces in that direction with the neutral pieces between them; neutral pieces at a run's edges
 * belong to the surrounding text.
 */
function turnRuns(units, flip) {
    const out = [];
    let i = 0;
    while (i < units.length) {
        if (units[i].dir !== flip) {
            out.push(units[i]);
            i++;
            continue;
        }
        let end = i;
        let j = i + 1;
        while (j < units.length && units[j].dir !== (flip === "R" ? "L" : "R")) {
            if (units[j].dir === flip) {
                end = j;
            }
            j++;
        }
        for (let k = end; k >= i; k--) {
            out.push(units[k].dir === "N" ? turned(units[k]) : units[k]);
        }
        i = end + 1;
    }
    return out;
}

/** Right to left and left to right letters (digits count as left to right) in [text]. */
function letterCounts(text) {
    let rtl = 0;
    let ltr = 0;
    for (const c of text) {
        if (DIGIT.test(c) || (LTR_LETTER.test(c) && !RTL_LETTER.test(c))) {
            ltr++;
        } else if (RTL_LETTER.test(c) && !MARK.test(c)) {
            rtl++;
        }
    }
    return { rtl, ltr };
}

/**
 * A line with right to left text, from its pieces' positions. [pageDirection] decides lines that
 * mix both directions: a line of an Arabic page with several English names is still read from the
 * right.
 */
function bidiLine(units, pageDirection) {
    // pdf.js adds empty-width "spaces" where a letter is drawn back over the one before (vowel
    // marks); those are not gaps between words. Real gaps are measured below.
    const tallest = Math.max(...units.map((u) => u.height));
    const kept = units.filter((u) => !(/^\s*$/u.test(u.str) && u.width < 0.1 * tallest));
    let sorted = glueMarks(kept).sort((a, b) => a.x - b.x);
    // Spaces where the page leaves a gap between pieces.
    const spaced = [];
    sorted.forEach((unit, i) => {
        if (i > 0) {
            const previous = sorted[i - 1];
            const gap = unit.x - (previous.x + previous.width);
            if (needsSpace(previous, unit, gap > gapFor(previous, unit))) {
                spaced.push(spaceUnit());
            }
        }
        spaced.push(unit);
    });
    sorted = spaced;
    let rtl = 0;
    let ltr = 0;
    for (const unit of sorted) {
        unit.dir ??= direction(unit.str);
        const counts = letterCounts(unit.str);
        rtl += counts.rtl;
        ltr += counts.ltr;
    }
    const share = rtl / Math.max(1, rtl + ltr);
    const lineDirection = share >= 0.8 ? "R" : share <= 0.2 ? "L" : pageDirection;
    if (lineDirection === "L") {
        // A left to right line with some right to left words.
        return turnRuns(sorted, "R");
    }
    // A right to left line: read from the right; left to right runs keep their own order. Pieces
    // with several letters are already in reading order (pdf.js turns them).
    const reversed = sorted.slice().reverse().map((unit) => (unit.dir === "N" ? turned(unit) : unit));
    return unturnLtrRuns(reversed);
}

/** After reversing a right to left line, puts each left to right run back in its own order. */
function unturnLtrRuns(units) {
    const out = [];
    let i = 0;
    while (i < units.length) {
        if (units[i].dir !== "L") {
            out.push(units[i]);
            i++;
            continue;
        }
        let end = i;
        let j = i + 1;
        while (j < units.length && units[j].dir !== "R") {
            if (units[j].dir === "L") {
                end = j;
            }
            j++;
        }
        for (let k = end; k >= i; k--) {
            // Neutral pieces inside the run were turned with the line; turn them back.
            out.push(units[k].dir === "N" ? turned(units[k]) : units[k]);
        }
        i = end + 1;
    }
    return out;
}

function lineUnits(line, pageDirection) {
    if (line[0]?.piece.line !== undefined) {
        return line.map(({ piece, index }) => ({ str: piece.str, src: new Array(piece.str.length).fill(index) }));
    }
    const units = line.map(unitOf);
    if (!units.every((u) => Number.isFinite(u.x) && Number.isFinite(u.width))) {
        return plainLine(units);
    }
    if (!units.some((u) => direction(u.str) === "R")) {
        return ltrLine(units);
    }
    return bidiLine(units, pageDirection);
}

/**
 * The text of a page's pieces in reading order, and for each of its characters the index of the
 * piece it came from (-1 for spaces and line breaks that were added).
 *
 * @param {Piece[]} pieces
 * @returns {{text: string, sources: number[]}}
 */
export function readingText(pieces) {
    let text = "";
    const sources = [];
    const pageDirection = directionOfPage(pieces);
    splitLines(pieces).forEach((line, n) => {
        if (n > 0) {
            text += "\n";
            sources.push(-1);
        }
        for (const unit of lineUnits(line, pageDirection)) {
            text += unit.str;
            sources.push(...unit.src);
        }
    });
    return { text, sources };
}

/** "R" for a page with more right to left letters than others, "L" otherwise. */
function directionOfPage(pieces) {
    let rtl = 0;
    let ltr = 0;
    for (const piece of pieces) {
        if (typeof piece.str === "string") {
            const counts = letterCounts(foldPresentationForms(piece.str));
            rtl += counts.rtl;
            ltr += counts.ltr;
        }
    }
    return rtl >= ltr ? "R" : "L";
}

/**
 * The lines of a page that hold right to left text, as words in reading order with their place on
 * the page.
 *
 * @param {Piece[]} pieces
 * @param {(text: string, index: number) => number} measure width of [text] in the font of piece
 *   [index], in any unit
 * @returns {{indexes: number[], words: {str: string, x0: number, x1: number, index: number}[]}[]}
 *   the pieces that make up each line, and its words with the piece each starts in
 */
export function rightToLeftLines(pieces, measure) {
    const pageDirection = directionOfPage(pieces);
    const lines = [];
    for (const line of splitLines(pieces)) {
        const placed = line.every(({ piece }) => Number.isFinite(piece.x) && Number.isFinite(piece.width));
        if (placed && line.some(({ piece }) => direction(foldPresentationForms(piece.str)) === "R")) {
            const words = lineWords(lineUnits(line, pageDirection), measure);
            lines.push({ indexes: line.map(({ index }) => index), words });
        }
    }
    return lines;
}

/** The words of a line's units, which are in reading order; a unit may hold several words, or a part of one. */
function lineWords(units, measure) {
    const words = [];
    let word = null;
    for (const unit of units) {
        if (unit.x === undefined) {
            word = null;
            continue;
        }
        const index = unit.src[0];
        const parts = unit.str.split(/(\s+)/u).filter((str) => str !== "")
            .map((str) => ({ str, src: [], dir: direction(str), size: measure(str, index) }));
        const total = parts.reduce((sum, part) => sum + part.size, 0) || 1;
        parts.forEach((part, i) => {
            part.id = i;
        });
        // Where each part is drawn: along the unit's direction, runs of the other one turned around.
        const drawn = unit.dir === "R" ? unturnLtrRuns(parts) : turnRuns(parts, "R");
        let done = 0;
        for (const part of drawn) {
            const size = part.size / total * unit.width;
            const x0 = unit.dir === "R" ? unit.x + unit.width - done - size : unit.x + done;
            Object.assign(parts[part.id], { x0, x1: x0 + size });
            done += size;
        }
        for (const part of parts) {
            if (/^\s/u.test(part.str)) {
                word = null;
            } else if (word === null) {
                word = { str: part.str, x0: part.x0, x1: part.x1, index };
                words.push(word);
            } else {
                word.str += part.str;
                word.x0 = Math.min(word.x0, part.x0);
                word.x1 = Math.max(word.x1, part.x1);
            }
        }
    }
    return words;
}

const spanPieces = new WeakMap();

/**
 * Remembers where on its page each span of a pdf.js text layer is drawn. [divs] are the layer's
 * textDivs, one for each text item of [items], in order. (The spans' boxes on screen will not do:
 * pdf.js leaves single letters at the browser's own width, not their width on the page.)
 */
export function rememberSpanPieces(divs, items) {
    const pieces = piecesFromTextItems(items.filter((item) => typeof item.str === "string"));
    divs.forEach((div, i) => {
        if (pieces[i] !== undefined) {
            spanPieces.set(div, pieces[i]);
        }
    });
}

/** Remembers a word put on the page by textlayer.js. */
export function rememberSpanPiece(span, piece) {
    spanPieces.set(span, piece);
}

/** A text layer span as a piece, where it is drawn; [str] is its text by default. */
export function spanPiece(span, str = span.textContent) {
    const known = spanPieces.get(span);
    if (known !== undefined) {
        return { ...known, str };
    }
    const r = span.getBoundingClientRect();
    return {
        str,
        x: r.left,
        y: r.bottom,
        width: r.width,
        height: r.height,
        eol: span.nextElementSibling?.tagName === "BR",
    };
}

/** Pieces for [readingText] from pdf.js text content items. */
export function piecesFromTextItems(items) {
    return items.map((item) => {
        if (typeof item.str !== "string") {
            return { str: undefined };
        }
        const t = item.transform;
        if (!Array.isArray(t)) {
            return { str: item.str, eol: item.hasEOL === true };
        }
        // Along and across the line, so that text drawn sideways (a turned slide) has lines too.
        const angle = Math.atan2(t[1], t[0]);
        const cos = Math.cos(angle);
        const sin = Math.sin(angle);
        return {
            str: item.str,
            x: t[4] * cos + t[5] * sin,
            y: t[5] * cos - t[4] * sin,
            width: item.width,
            height: item.height || Math.hypot(t[2], t[3]),
            eol: item.hasEOL === true,
        };
    });
}

/**
 * Which pieces hold [sentence], for marking the sentence being read aloud. Spaces are left out of
 * the comparison: the page and the reader may put them in different places.
 *
 * @param {Piece[]} pieces
 * @param {string} sentence
 * @returns {number[]} indexes of the pieces, empty when the sentence is not found
 */
export function findSpokenPieces(pieces, sentence) {
    const target = foldPresentationForms(sentence).replace(/\s+/gu, "").toLowerCase();
    if (target === "") {
        return [];
    }
    const { text, sources } = readingText(pieces);
    let key = "";
    const keySources = [];
    for (let i = 0; i < text.length; i++) {
        if (!/\s/u.test(text[i])) {
            const lower = text[i].toLowerCase();
            key += lower;
            for (let k = 0; k < lower.length; k++) {
                keySources.push(sources[i]);
            }
        }
    }
    // Long sentences are found by their beginning; the page may break them differently.
    const at = key.indexOf(target.substring(0, 40));
    if (at < 0) {
        return [];
    }
    const found = new Set();
    for (let i = at; i < Math.min(key.length, at + target.length); i++) {
        if (keySources[i] >= 0) {
            found.add(keySources[i]);
        }
    }
    return Array.from(found).sort((a, b) => a - b);
}
