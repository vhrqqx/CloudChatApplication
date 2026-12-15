import { test } from "node:test";
import assert from "node:assert/strict";
import { initialCrop, cropRect, moveCrop } from "./avatarCrop.js";
import { presets } from "./avatarPresets.js";

test("the 24 choices have distinct assets and names", () => {
  assert.equal(new Set(presets.map((p) => p.src)).size, 24);
  assert.equal(new Set(presets.map((p) => p.name)).size, 24);
});

test("the starting crop is centered in either orientation", () => {
  assert.deepEqual(cropRect({ width: 600, height: 400 }, initialCrop), { left: 100, top: 0, size: 400 });
  assert.deepEqual(cropRect({ width: 400, height: 600 }, initialCrop), { left: 0, top: 100, size: 400 });
});

test("dragging and zooming always cover the whole avatar without empty borders", () => {
  for (const image of [{width: 800, height: 1200}, {width: 1600, height: 800}]) {
    for (const zoom of [0, 1, 1.5, 4, 5]) {
      const moved = moveCrop(image, initialCrop, 10, -10, zoom);
      const { left, top, size } = cropRect(image, moved);
      assert.ok(moved.zoom >= 1 && moved.zoom <= 4);
      assert.equal(left, 0);
      assert.equal(top + size, image.height);
    }
  }
});
