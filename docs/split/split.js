"use strict";
/*
 * Shows a group that someone shared from Wally. Everything comes from the part of the link after the #,
 * which a browser never sends to a server. Nothing is stored and nothing is contacted.
 * The app writes the link in core/.../Statement.kt.
 */

/** Unpacks "raw deflate" data. Written out because older iPhones can't do it themselves. */
function inflate(src) {
  let pos = 0, hold = 0, held = 0;
  const out = [];
  const bits = (n) => {
    while (held < n) {
      if (pos >= src.length) throw new Error("cut off");
      hold |= src[pos++] << held; held += 8;
    }
    const v = hold & ((1 << n) - 1);
    hold >>>= n; held -= n;
    return v;
  };
  const tree = (lengths) => {
    const count = new Uint16Array(16), start = new Uint16Array(16), symbols = [];
    lengths.forEach((l) => count[l]++);
    count[0] = 0;
    for (let i = 1; i < 16; i++) start[i] = start[i - 1] + count[i - 1];
    lengths.forEach((l, s) => { if (l) symbols[start[l]++] = s; });
    return { count, symbols };
  };
  const read = (t) => {
    let code = 0, first = 0, index = 0;
    for (let l = 1; l < 16; l++) {
      code |= bits(1);
      const c = t.count[l];
      if (code - first < c) return t.symbols[index + code - first];
      index += c; first = (first + c) << 1; code <<= 1;
    }
    throw new Error("damaged");
  };
  const LEN = [3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258];
  const LEN_MORE = [0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0];
  const DIST = [1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577];
  const DIST_MORE = [0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13];
  const ORDER = [16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15];
  let last;
  do {
    last = bits(1);
    const type = bits(2);
    if (type === 3) throw new Error("damaged");
    if (type === 0) {
      hold = 0; held = 0;
      const n = src[pos] | (src[pos + 1] << 8);
      pos += 4;
      if (!(pos + n <= src.length)) throw new Error("cut off");
      for (let i = 0; i < n; i++) out.push(src[pos++]);
      continue;
    }
    let literals, distances;
    if (type === 1) {
      literals = tree(Array.from({ length: 288 }, (_, i) => (i < 144 ? 8 : i < 256 ? 9 : i < 280 ? 7 : 8)));
      distances = tree(Array(30).fill(5));
    } else {
      const nl = bits(5) + 257, nd = bits(5) + 1, nc = bits(4) + 4;
      const small = Array(19).fill(0);
      for (let i = 0; i < nc; i++) small[ORDER[i]] = bits(3);
      const codes = tree(small), lengths = [];
      while (lengths.length < nl + nd) {
        const s = read(codes);
        if (s < 16) { lengths.push(s); continue; }
        const value = s === 16 ? lengths[lengths.length - 1] : 0;
        let n = s === 16 ? 3 + bits(2) : s === 17 ? 3 + bits(3) : 11 + bits(7);
        while (n--) lengths.push(value);
      }
      literals = tree(lengths.slice(0, nl));
      distances = tree(lengths.slice(nl, nl + nd));
    }
    for (;;) {
      const s = read(literals);
      if (s === 256) break;
      if (s < 256) { out.push(s); continue; }
      const n = LEN[s - 257] + bits(LEN_MORE[s - 257]);
      const d = read(distances);
      const from = out.length - DIST[d] - bits(DIST_MORE[d]);
      if (!(from >= 0) || out.length > 2000000) throw new Error("damaged");
      for (let i = 0; i < n; i++) out.push(out[from + i]);
    }
  } while (!last);
  return Uint8Array.from(out);
}

/** Turns the part after the # into a group, or throws if the link is damaged. */
function decode(code) {
  const raw = atob(code.replace(/-/g, "+").replace(/_/g, "/"));
  const data = JSON.parse(new TextDecoder().decode(inflate(Uint8Array.from(raw, (c) => c.charCodeAt(0)))));
  if (data.v !== 1) throw new Error("newer");
  const pairs = (list) => { const m = new Map(); for (let i = 0; i < list.length; i += 2) m.set(list[i], list[i + 1]); return m; };
  const g = {
    name: String(data.g), on: data.d, people: data.p.map(String), me: data.m, omitted: data.o, note: String(data.n),
    lines: data.x.map(([title, day, minor, paid, owed, settled]) => ({ title: String(title), day, minor, paid: pairs(paid), owed: pairs(owed), settled: settled === 1 })),
    totals: data.t.map(([paid, owed]) => ({ paid, owed })),
    debts: data.s.map(([from, to, minor]) => ({ from, to, minor })),
  };
  if (!g.people[g.me] || g.totals.length !== g.people.length) throw new Error("damaged");
  return g;
}

function money(minor) {
  const whole = String(Math.floor(minor / 100)).replace(/\B(?=(\d{3})+(?!\d))/g, ",");
  return "Rs " + whole + (minor % 100 ? "." + String(minor % 100).padStart(2, "0") : "");
}

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
function date(day) {
  const d = new Date(day * 86400000);
  return d.getUTCDate() + " " + MONTHS[d.getUTCMonth()] + " " + d.getUTCFullYear();
}

/** Names and titles are always added as plain text, so a link can't put code on the page. */
function el(tag, className, ...children) {
  const e = document.createElement(tag);
  if (className) e.className = className;
  children.forEach((c) => { if (c !== null && c !== undefined) e.append(c); });
  return e;
}

function show(g, you) {
  const page = document.getElementById("page");
  const name = (p) => (p === you ? "You" : g.people[p]);
  const pays = (d) => name(d.from) + (d.from === you ? " pay " : " pays ") + (d.to === you ? "you" : g.people[d.to]);
  const sender = g.people[g.me];
  document.title = g.name + ", shared expenses";

  const pick = el("div", "chips");
  g.people.forEach((p, i) => {
    const b = el("button", "", p);
    b.type = "button";
    b.setAttribute("aria-pressed", String(i === you));
    b.onclick = () => { show(g, i === you ? null : i); document.querySelectorAll(".chips button")[i].focus(); };
    pick.append(b);
  });

  const mine = g.debts.filter((d) => d.from === you || d.to === you);
  const rest = g.debts.filter((d) => !mine.includes(d));
  const answer = el("div", "panel");
  answer.setAttribute("aria-live", "polite");
  if (you !== null) {
    if (!mine.length) answer.append(el("p", "answer", "You're settled up."));
    mine.forEach((d) => answer.append(el("p", "answer", pays(d) + " " + money(d.minor))));
  }
  const iPay = mine.some((d) => d.from === you && d.to === g.me);
  const howToPay = () => {
    const box = el("div", "", el("p", "soft", "How to pay " + sender), el("p", "", ""));
    box.lastChild.textContent = g.note; box.lastChild.style.whiteSpace = "pre-wrap";
    if (navigator.clipboard) {
      const copy = el("button", "copy", "Copy");
      copy.type = "button";
      copy.onclick = () => navigator.clipboard.writeText(g.note).then(() => { copy.textContent = "Copied"; });
      box.append(copy);
    }
    return box;
  };
  if (iPay && g.note) answer.append(howToPay());

  const row = (left, right) => el("div", "row", el("div", "", left), el("div", "money", right));
  const debts = (list) => el("div", "panel rows", ...list.map((d) => row(pays(d), money(d.minor))));

  const expenses = g.lines.map((l) => {
    const payers = [...l.paid.keys()], others = [...l.owed.keys()];
    const who = l.settled ? payers.map(name).join(" and ") + " paid " + others.map((p) => (p === you ? "you" : g.people[p])).join(" and ") : payers.map(name).join(" and ") + " paid";
    const text = el("div", "", el("div", "", l.settled ? who : l.title), el("div", "soft", (l.settled ? "" : who + ", ") + date(l.day)));
    if (l.settled) return el("div", "row", text, el("div", "money", money(l.minor)));
    const part = you === null ? null : el("div", "soft", l.owed.has(you) ? "Your part " + money(l.owed.get(you)) : "Not yours");
    const parts = el("div", "parts", ...others.map((p) => el("div", "part", el("span", "", name(p)), el("span", "money", money(l.owed.get(p))))));
    return el("details", "", el("summary", "row", text, el("div", "money", money(l.minor), part)), parts);
  });

  const table = el("table", "", el("tr", "", el("th", "", "Name"), el("th", "money", "Paid"), el("th", "money", "Their part")));
  g.totals.forEach((t, p) => table.append(el("tr", "", el("td", "", name(p)), el("td", "money", money(t.paid)), el("td", "money", money(t.owed)))));

  page.replaceChildren(
    el("h1", "", g.name),
    el("p", "soft", "Shared by " + sender + " on " + date(g.on)),
    el("p", "ask", you === null ? "Who are you? Tap your name." : "Showing it for " + g.people[you]),
    pick,
    el("div", ""),
  );
  page.lastChild.style.height = "16px";
  if (you !== null) page.append(answer);
  if (you === null && !g.debts.length) page.append(el("div", "panel", el("p", "answer", "Everyone is settled up.")));
  if (rest.length) page.append(el("h2", "", you === null ? "Who pays whom" : "The others"), debts(rest));
  if (you === null && g.note && g.debts.some((d) => d.to === g.me)) page.append(el("div", "panel", howToPay()));
  if (expenses.length) page.append(el("h2", "", "Expenses"), el("div", "panel rows", ...expenses));
  if (g.omitted) page.append(el("p", "soft", "And " + g.omitted + " older ones, which are part of the totals."));
  page.append(
    el("h2", "", "Everyone"), el("div", "panel rows", table),
    el("footer", "soft",
      el("p", "", "This is how things stood on " + date(g.on) + ". It doesn't change by itself, so ask " + sender + " for a new link later."),
      el("p", "", "Everything here is inside the link. Nothing is stored online, but anyone with the link can read it.")),
  );
}

function start() {
  const page = document.getElementById("page");
  const code = location.hash.slice(1);
  try {
    if (!code) throw new Error("empty");
    show(decode(code), null);
  } catch (e) {
    const text = e.message === "newer" ? "This link is from a newer version of Wally. Reload the page to try again."
      : code ? "This link isn't complete. Ask for it again, and open it straight from the message." : "Open this page from a link that someone shared with you from Wally.";
    page.replaceChildren(el("h1", "", "Shared expenses"), el("p", "soft", text));
  }
}

if (typeof document !== "undefined") { window.addEventListener("hashchange", start); start(); } else module.exports = { decode, money, date };
