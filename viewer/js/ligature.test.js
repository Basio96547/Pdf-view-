import fs from "node:fs";
import { createRequire } from "node:module";
import os from "node:os";
import path from "node:path";
import { pathToFileURL } from "node:url";
import { afterAll, describe, expect, it } from "vitest";
import { GlobalWorkerOptions, getDocument } from "pdfjs-dist/legacy/build/pdf.mjs";
import { joinTextItems } from "./ai.js";
import { patchPdfWorker } from "../../pdfjs_patch.js";

const build = path.dirname(createRequire(import.meta.url).resolve("pdfjs-dist/build/pdf.worker.mjs"));
const folder = fs.mkdtempSync(path.join(os.tmpdir(), "pdfjs-"));
afterAll(() => fs.rmSync(folder, { recursive: true }));

/** A one-line PDF drawn from the left with [codes]; [names] gives the text of each code in hex. */
function pdf(codes, names) {
    const map = "/CIDInit /ProcSet findresource begin 12 dict begin begincmap /CMapType 2 def\n" +
        "1 begincodespacerange <00> <FF> endcodespacerange\n" +
        `${Object.keys(names).length} beginbfchar\n` +
        Object.entries(names).map(([code, hex]) => `<${code}> <${hex}>`).join("\n") +
        "\nendbfchar endcmap end end";
    const page = `BT /F1 12 Tf 50 700 Td <${codes}> Tj ET`;
    const objects = [
        "<< /Type /Catalog /Pages 2 0 R >>",
        "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 600 800] /Contents 4 0 R " +
            "/Resources << /Font << /F1 5 0 R >> >> >>",
        `<< /Length ${page.length} >>\nstream\n${page}\nendstream`,
        "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /ToUnicode 6 0 R >>",
        `<< /Length ${map.length} >>\nstream\n${map}\nendstream`,
    ];
    let file = "%PDF-1.7\n";
    const offsets = objects.map((body, i) => {
        const at = file.length;
        file += `${i + 1} 0 obj\n${body}\nendobj\n`;
        return at;
    });
    const start = file.length;
    file += `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n` +
        offsets.map((at) => `${String(at).padStart(10, "0")} 00000 n \n`).join("") +
        `trailer << /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${start}\n%%EOF`;
    return new TextEncoder().encode(file);
}

async function read(data) {
    const document = await getDocument({ data, verbosity: 0 }).promise;
    const { items } = await (await document.getPage(1)).getTextContent();
    return joinTextItems(items);
}

describe("patchPdfWorker", () => {
    it("reads a glyph that stands for لا in the right order, and leaves others alone", async () => {
        const worker = path.join(folder, "pdf.worker.mjs");
        const legacy = path.join(build, "../legacy/build/pdf.worker.mjs");
        fs.writeFileSync(worker, patchPdfWorker(fs.readFileSync(legacy, "utf8")));
        GlobalWorkerOptions.workerSrc = pathToFileURL(worker).href;
        // "لا تفيد" from the left: د ي ف ت, a space, and one glyph for لا.
        const names = { 41: "062F", 42: "064A", 43: "0641", 44: "062A", 45: "0020", 46: "06440627" };
        expect(await read(pdf("414243444546", names))).toBe("لا تفيد");
        // The same for a Latin glyph: "fi" is not turned.
        expect(await read(pdf("4142", { 41: "00660069", 42: "0078" }))).toBe("fix");
    });

    it("applies to the worker that is built into the app", () => {
        const source = fs.readFileSync(path.join(build, "pdf.worker.mjs"), "utf8");
        expect(patchPdfWorker(source)).not.toBe(source);
        expect(() => patchPdfWorker("")).toThrow();
    });
});
