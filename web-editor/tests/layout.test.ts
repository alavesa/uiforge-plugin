import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { join } from "node:path";
import { layout, quantize, viewportForWindow } from "../src/layout";
import type { Element } from "../src/model";

const vectors = JSON.parse(readFileSync(join(import.meta.dirname, "..", "..", "schema", "layout-vectors.json"), "utf8")) as {
  images: Record<string, { width: number; height: number }>;
  scaleSteps: number[];
  elements: Element[];
  runs: { width: number; height: number; vertical: "TOP" | "CENTER" | "BOTTOM"; placed: { id: string; x: number; y: number; w: number; h: number; z: number; exactX: boolean; exactY: boolean; scale: number }[] }[];
};

test("layout reproduces every placement the Java engine computed", () => {
  for (const run of vectors.runs) {
    const placed = layout(vectors.elements, { width: run.width, height: run.height }, run.vertical, (k) => vectors.images[k], vectors.scaleSteps);
    assert.equal(placed.length, run.placed.length, `${run.width}x${run.height} ${run.vertical}`);
    placed.forEach((p, i) => {
      const e = run.placed[i]!;
      const got = { id: p.element.id, x: p.x, y: p.y, w: p.width, h: p.height, z: p.z, exactX: p.exactX, exactY: p.exactY, scale: p.scale };
      assert.deepEqual(got, e, `${run.width}x${run.height} ${run.vertical} #${i}`);
    });
  }
});

test("scale quantisation and window scale rule match core", () => {
  assert.equal(quantize(0.7, [1, 0.5, 2]), 0.5);
  assert.equal(quantize(0.76, [1, 0.5, 2]), 1);
  assert.equal(quantize(0.75, [1, 0.5, 2]), 0.5);
  assert.deepEqual(viewportForWindow(1920, 1080, 0), { width: 480, height: 270, scale: 4 });
  assert.deepEqual(viewportForWindow(1280, 720, 0), { width: 427, height: 240, scale: 3 });
  assert.deepEqual(viewportForWindow(640, 480, 0), { width: 320, height: 240, scale: 2 });
  assert.deepEqual(viewportForWindow(1920, 1080, 2), { width: 960, height: 540, scale: 2 });
});
