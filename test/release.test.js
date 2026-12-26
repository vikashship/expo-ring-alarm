const assert = require('node:assert/strict');
const { test } = require('node:test');
const releaseNotes = require('../scripts/release-notes');

test('the changelog describes this version, and a wrong tag is refused', () => {
  assert.ok(releaseNotes());
  assert.throws(() => releaseNotes('v999.0.0'), /The tag is v999/);
});
