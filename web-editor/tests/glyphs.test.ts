import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { Allocator, decompose, glyphAdvance, glyphKey, nextCodepoint, spaceKey, textAdvance } from "../src/glyphs";
import { textWidth } from "../src/fonts";
import { ASCII_ROWS, asciiJson } from "../src/packbuilder";
import { ZipWriter, crc32 } from "../src/zip";

test("space decomposition is exact and minimal over the whole single range", () => {
  for (let q = -8191; q <= 8191; q++) {
    const parts = decompose(q);
    const sum = parts.reduce((a, b) => a + b, 0);
    assert.equal(sum, q);
    const bits = Math.abs(q).toString(2).split("1").length - 1;
    assert.equal(parts.length, bits, `count for ${q}`);
  }
  assert.equal(spaceKey(4), "1");
  assert.equal(spaceKey(-1), "-0.25");
  assert.equal(spaceKey(3), "0.75");
  assert.equal(spaceKey(-6), "-1.5");
});

test("allocator is append-only and reload-stable", () => {
  const a = new Allocator();
  const g = a.glyph(glyphKey("panel", 90, 90, 0, 100));
  const s = a.space(4);
  assert.equal(g, 0xe000);
  assert.equal(s, 0xe001);
  const b = new Allocator(a.lock());
  assert.equal(b.glyph("panel@90@90#0"), g);
  assert.equal(b.space(4), s);
  assert.equal(b.glyph("new@8@7#0"), 0xe002);
  assert.equal(nextCodepoint(0xf8ff), 0xf0000);
  assert.equal(nextCodepoint(0x10fffd), -1);
});

test("advance formulas match core", () => {
  assert.equal(glyphAdvance(16, 16, 16), 17);
  assert.equal(glyphAdvance(5, 24, 12), 11);
  assert.equal(textAdvance("Hello, world! @~", 8, false), textWidth("Hello, world! @~", false));
  assert.equal(textAdvance("A", 16, false), 11);
  assert.equal(textAdvance("A", 16, true), 12);
});

test("ascii rows equal the extracted vanilla grid", () => {
  const rows = JSON.parse(readFileSync(join(import.meta.dirname, "ascii_chars.json"), "utf8")) as string[];
  assert.deepEqual(ASCII_ROWS, rows);
  assert.ok(/^[\x20-\x7e\n]*$/.test(asciiJson({ chars: ASCII_ROWS })), "font json is ASCII-only");
});

test("zip writer produces a readable archive with correct CRCs", () => {
  assert.equal(crc32(new TextEncoder().encode("The quick brown fox jumps over the lazy dog")), 0x414fa339);
  const z = new ZipWriter();
  z.add("b.txt", "B");
  z.add("a/x.json", "{}");
  const bytes = z.toBytes();
  assert.deepEqual(z.names(), ["a/x.json", "b.txt"]);
  const view = new DataView(bytes.buffer);
  assert.equal(view.getUint32(0, true), 0x04034b50, "local header signature");
  assert.equal(view.getUint32(bytes.length - 22, true), 0x06054b50, "end of central directory");
  assert.equal(view.getUint16(bytes.length - 22 + 10, true), 2, "two entries");
  assert.throws(() => z.add("../evil", "x"));
});
