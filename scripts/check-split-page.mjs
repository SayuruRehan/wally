// Reads a link made by the app with the web page's own code, so that the two can't drift apart.
// Usage: node scripts/check-split-page.mjs SAMPLE (written by SplitsTest with -Dwally.sample=SAMPLE)
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import { deflateRawSync } from "node:zlib";

const { decode, money, date } = createRequire(import.meta.url)("../docs/split/split.js");
const g = decode(readFileSync(process.argv[2], "utf8"));
assert.equal(g.name, 'Ella "trip" ☕');
assert.deepEqual(g.people, ["Rehan", "Kamal", "නිමල්"]);
assert.equal(date(g.on), "1 Jan 2027");
assert.equal(g.lines.length, 3);
assert.equal(g.lines[0].settled, true);
assert.equal(g.lines[1].title, "Dinner <b>");
assert.deepEqual([...g.lines[1].owed], [[0, 300017], [1, 300017], [2, 300016]]);
assert.deepEqual(g.debts[0], { from: 2, to: 0, minor: 260016 });
assert.equal(g.note, "Bank of Somewhere\n123");
assert.equal(money(260016), "Rs 2,600.16");
assert.equal(money(123456700), "Rs 1,234,567");

// Every way the data can be packed, and damaged links.
const pack = (o, options) => deflateRawSync(JSON.stringify(o), options).toString("base64url");
const big = { v: 1, g: "Big", d: 1, p: ["A", "B"], m: 0, o: 0, n: "", t: [[1, 1], [1, 1]], s: [], x: Array.from({ length: 800 }, (_, i) => [`Expense ${(i * 7919) % 1009}`, i, i * 31, [0, i * 31], [1, i * 31], 0]) };
for (const options of [{ level: 0 }, { level: 1 }, { level: 9 }, { strategy: 4 }]) assert.equal(decode(pack(big, options)).lines[799].minor, 799 * 31);
const good = pack(big);
for (const bad of ["x", good.slice(0, 200), good.slice(5), pack({ v: 2 }), pack({ v: 1 }), "%%%"]) assert.throws(() => decode(bad));
console.log("ok: the web page reads what the app writes");
