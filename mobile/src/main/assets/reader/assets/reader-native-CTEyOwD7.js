// src/vendor/foliate/epubcfi.js
var findIndices = (arr, f) => arr.map((x, i, a) => f(x, i, a) ? i : null).filter((x) => x != null);
var splitAt = (arr, is) => [
	-1,
	...is,
	arr.length
].reduce(({ xs, a }, b) => ({
	xs: xs?.concat([arr.slice(a + 1, b)]) ?? [],
	a: b
}), {}).xs;
var concatArrays = (a, b) => a.slice(0, -1).concat([a[a.length - 1].concat(b[0])]).concat(b.slice(1));
var isNumber = /\d/;
var isCFI = /^epubcfi\((.*)\)$/;
var escapeCFI = (str) => str.replace(/[\^[\](),;=]/g, "^$&");
var wrap = (x) => isCFI.test(x) ? x : `epubcfi(${x})`;
var unwrap = (x) => x.match(isCFI)?.[1] ?? x;
var lift = (f) => (...xs) => `epubcfi(${f(...xs.map((x) => x.match(isCFI)?.[1] ?? x))})`;
var joinIndir = lift((...xs) => xs.join("!"));
var tokenizer = (str) => {
	const tokens = [];
	let state, escape, value = "";
	const push = (x) => (tokens.push(x), state = null, value = "");
	const cat = (x) => (value += x, escape = false);
	for (const char of Array.from(str.trim()).concat("")) {
		if (char === "^" && !escape) {
			escape = true;
			continue;
		}
		if (state === "!") push(["!"]);
		else if (state === ",") push([","]);
		else if (state === "/" || state === ":") {
			if (isNumber.test(char)) {
				cat(char);
				continue;
			} else push([state, parseInt(value)]);
		} else if (state === "~") {
			if (isNumber.test(char) || char === ".") {
				cat(char);
				continue;
			} else push(["~", parseFloat(value)]);
		} else if (state === "@") {
			if (char === ":") {
				push(["@", parseFloat(value)]);
				state = "@";
				continue;
			}
			if (isNumber.test(char) || char === ".") {
				cat(char);
				continue;
			} else push(["@", parseFloat(value)]);
		} else if (state === "[") {
			if (char === ";" && !escape) {
				push(["[", value]);
				state = ";";
			} else if (char === "," && !escape) {
				push(["[", value]);
				state = "[";
			} else if (char === "]" && !escape) push(["[", value]);
			else cat(char);
			continue;
		} else if (state?.startsWith(";")) {
			if (char === "=" && !escape) {
				state = `;${value}`;
				value = "";
			} else if (char === ";" && !escape) {
				push([state, value]);
				state = ";";
			} else if (char === "]" && !escape) push([state, value]);
			else cat(char);
			continue;
		}
		if (char === "/" || char === ":" || char === "~" || char === "@" || char === "[" || char === "!" || char === ",") state = char;
	}
	return tokens;
};
var findTokens = (tokens, x) => findIndices(tokens, ([t]) => t === x);
var parser = (tokens) => {
	const parts = [];
	let state;
	for (const [type, val] of tokens) {
		if (type === "/") parts.push({ index: val });
		else {
			const last = parts[parts.length - 1];
			if (type === ":") last.offset = val;
			else if (type === "~") last.temporal = val;
			else if (type === "@") last.spatial = (last.spatial ?? []).concat(val);
			else if (type === ";s") last.side = val;
			else if (type === "[") {
				if (state === "/" && val) last.id = val;
				else {
					last.text = (last.text ?? []).concat(val);
					continue;
				}
			}
		}
		state = type;
	}
	return parts;
};
var parserIndir = (tokens) => splitAt(tokens, findTokens(tokens, "!")).map(parser);
var parse = (cfi) => {
	const tokens = tokenizer(unwrap(cfi));
	const commas = findTokens(tokens, ",");
	if (!commas.length) return parserIndir(tokens);
	const [parent, start, end] = splitAt(tokens, commas).map(parserIndir);
	return {
		parent,
		start,
		end
	};
};
var partToString = ({ index, id, offset, temporal, spatial, text, side }) => {
	const param = side ? `;s=${side}` : "";
	return `/${index}` + (id ? `[${escapeCFI(id)}${param}]` : "") + (offset != null && index % 2 ? `:${offset}` : "") + (temporal ? `~${temporal}` : "") + (spatial ? `@${spatial.join(":")}` : "") + (text || !id && side ? "[" + (text?.map(escapeCFI)?.join(",") ?? "") + param + "]" : "");
};
var toInnerString = (parsed) => parsed.parent ? [
	parsed.parent,
	parsed.start,
	parsed.end
].map(toInnerString).join(",") : parsed.map((parts) => parts.map(partToString).join("")).join("!");
var toString = (parsed) => wrap(toInnerString(parsed));
var collapse = (x, toEnd) => typeof x === "string" ? toString(collapse(parse(x), toEnd)) : x.parent ? concatArrays(x.parent, x[toEnd ? "end" : "start"]) : x;
var buildRange = (from, to) => {
	if (typeof from === "string") from = parse(from);
	if (typeof to === "string") to = parse(to);
	from = collapse(from);
	to = collapse(to, true);
	const localFrom = from[from.length - 1], localTo = to[to.length - 1];
	const localParent = [], localStart = [], localEnd = [];
	let pushToParent = true;
	const len = Math.max(localFrom.length, localTo.length);
	for (let i = 0; i < len; i++) {
		const a = localFrom[i], b = localTo[i];
		pushToParent &&= a?.index === b?.index && !a?.offset && !b?.offset;
		if (pushToParent) localParent.push(a);
		else {
			if (a) localStart.push(a);
			if (b) localEnd.push(b);
		}
	}
	return toString({
		parent: from.slice(0, -1).concat([localParent]),
		start: [localStart],
		end: [localEnd]
	});
};
var compare = (a, b) => {
	if (typeof a === "string") a = parse(a);
	if (typeof b === "string") b = parse(b);
	if (a.start || b.start) return compare(collapse(a), collapse(b)) || compare(collapse(a, true), collapse(b, true));
	for (let i = 0; i < Math.max(a.length, b.length); i++) {
		const p = a[i] ?? [], q = b[i] ?? [];
		const maxIndex = Math.max(p.length, q.length) - 1;
		for (let i = 0; i <= maxIndex; i++) {
			const x = p[i], y = q[i];
			if (!x) return -1;
			if (!y) return 1;
			if (x.index > y.index) return 1;
			if (x.index < y.index) return -1;
			if (i === maxIndex) {
				if (x.offset > y.offset) return 1;
				if (x.offset < y.offset) return -1;
			}
		}
	}
	return 0;
};
var isTextNode = ({ nodeType }) => nodeType === 3 || nodeType === 4;
var isElementNode = ({ nodeType }) => nodeType === 1;
var getChildNodes = (node, filter) => {
	const nodes = Array.from(node.childNodes).filter((node) => isTextNode(node) || isElementNode(node));
	return filter ? nodes.map((node) => {
		const accept = filter(node);
		if (accept === NodeFilter.FILTER_REJECT) return null;
		else if (accept === NodeFilter.FILTER_SKIP) return getChildNodes(node, filter);
		else return node;
	}).flat().filter((x) => x) : nodes;
};
var indexChildNodes = (node, filter) => {
	const nodes = getChildNodes(node, filter).reduce((arr, node) => {
		let last = arr[arr.length - 1];
		if (!last) arr.push(node);
		else if (isTextNode(node)) {
			if (Array.isArray(last)) last.push(node);
			else if (isTextNode(last)) arr[arr.length - 1] = [last, node];
			else arr.push(node);
		} else if (isElementNode(last)) arr.push(null, node);
		else arr.push(node);
		return arr;
	}, []);
	if (isElementNode(nodes[0])) nodes.unshift("first");
	if (isElementNode(nodes[nodes.length - 1])) nodes.push("last");
	nodes.unshift("before");
	nodes.push("after");
	return nodes;
};
var partsToNode = (node, parts, filter) => {
	const { id } = parts[parts.length - 1];
	if (id) {
		const el = node.ownerDocument.getElementById(id);
		if (el) return {
			node: el,
			offset: 0
		};
	}
	for (const { index } of parts) {
		const newNode = node ? indexChildNodes(node, filter)[index] : null;
		if (newNode === "first") return { node: node.firstChild ?? node };
		if (newNode === "last") return { node: node.lastChild ?? node };
		if (newNode === "before") return {
			node,
			before: true
		};
		if (newNode === "after") return {
			node,
			after: true
		};
		node = newNode;
	}
	const { offset } = parts[parts.length - 1];
	if (!Array.isArray(node)) return {
		node,
		offset
	};
	let sum = 0;
	for (const n of node) {
		const { length } = n.nodeValue;
		if (sum + length >= offset) return {
			node: n,
			offset: offset - sum
		};
		sum += length;
	}
};
var nodeToParts = (node, offset, filter) => {
	let { id, parentNode } = node;
	while (filter && parentNode && parentNode !== node.ownerDocument.documentElement && filter(parentNode) === NodeFilter.FILTER_SKIP) parentNode = parentNode.parentNode;
	const indexed = indexChildNodes(parentNode, filter);
	const index = indexed.findIndex((x) => Array.isArray(x) ? x.some((x) => x === node) : x === node);
	const chunk = indexed[index];
	if (Array.isArray(chunk)) {
		let sum = 0;
		for (const x of chunk) if (x === node) {
			sum += offset;
			break;
		} else sum += x.nodeValue.length;
		offset = sum;
	}
	const part = {
		id,
		index,
		offset
	};
	return (parentNode !== node.ownerDocument.documentElement ? nodeToParts(parentNode, null, filter).concat(part) : [part]).filter((x) => x.index !== -1);
};
var fromRange = (range, filter) => {
	const { startContainer, startOffset, endContainer, endOffset } = range;
	const start = nodeToParts(startContainer, startOffset, filter);
	if (range.collapsed) return toString([start]);
	const end = nodeToParts(endContainer, endOffset, filter);
	return buildRange([start], [end]);
};
var toRange = (doc, parts, filter) => {
	const startParts = collapse(parts);
	const endParts = collapse(parts, true);
	const root = doc.documentElement;
	const start = partsToNode(root, startParts[0], filter);
	const end = partsToNode(root, endParts[0], filter);
	const range = doc.createRange();
	if (start.before) range.setStartBefore(start.node);
	else if (start.after) range.setStartAfter(start.node);
	else range.setStart(start.node, start.offset);
	if (end.before) range.setEndBefore(end.node);
	else if (end.after) range.setEndAfter(end.node);
	else range.setEnd(end.node, end.offset);
	return range;
};
var fromElements = (elements) => {
	const results = [];
	const { parentNode } = elements[0];
	const parts = nodeToParts(parentNode);
	for (const [index, node] of indexChildNodes(parentNode).entries()) {
		const el = elements[results.length];
		if (node === el) results.push(toString([parts.concat({
			id: el.id,
			index
		})]));
	}
	return results;
};
var toElement = (doc, parts) => partsToNode(doc.documentElement, collapse(parts)).node;
var fake = {
	fromIndex: (index) => wrap(`/6/${(index + 1) * 2}`),
	toIndex: (parts) => parts?.at(-1).index / 2 - 1
};
// src/vendor/foliate/progress.js
var assignIDs = (toc) => {
	let id = 0;
	const assignID = (item) => {
		item.id = id++;
		if (item.subitems) for (const subitem of item.subitems) assignID(subitem);
	};
	for (const item of toc) assignID(item);
	return toc;
};
var flatten = (items) => items.map((item) => item.subitems?.length ? [item, flatten(item.subitems)].flat() : item).flat();
var TOCProgress = class {
	async init({ toc, ids, splitHref, getFragment }) {
		assignIDs(toc);
		const items = flatten(toc);
		const grouped = /* @__PURE__ */ new Map();
		for (const [i, item] of items.entries()) {
			const [id, fragment] = await splitHref(item?.href) ?? [];
			const value = {
				fragment,
				item
			};
			if (grouped.has(id)) grouped.get(id).items.push(value);
			else grouped.set(id, {
				prev: items[i - 1],
				items: [value]
			});
		}
		const map = /* @__PURE__ */ new Map();
		for (const [i, id] of ids.entries()) if (grouped.has(id)) map.set(id, grouped.get(id));
		else map.set(id, map.get(ids[i - 1]));
		this.ids = ids;
		this.map = map;
		this.getFragment = getFragment;
	}
	getProgress(index, range) {
		if (!this.ids) return;
		const id = this.ids[index];
		const obj = this.map.get(id);
		if (!obj) return null;
		const { prev, items } = obj;
		if (!items) return prev;
		if (!range || items.length === 1 && !items[0].fragment) return items[0].item;
		const doc = range.startContainer.getRootNode();
		for (const [i, { fragment }] of items.entries()) {
			const el = this.getFragment(doc, fragment);
			if (!el) continue;
			if (range.comparePoint(el, 0) > 0) return items[i - 1]?.item ?? prev;
		}
		return items[items.length - 1].item;
	}
};
var SectionProgress = class {
	constructor(sections, sizePerLoc, sizePerTimeUnit) {
		this.sizes = sections.map((s) => s.linear != "no" && s.size > 0 ? s.size : 0);
		this.sizePerLoc = sizePerLoc;
		this.sizePerTimeUnit = sizePerTimeUnit;
		this.sizeTotal = this.sizes.reduce((a, b) => a + b, 0);
		this.sectionFractions = this.#getSectionFractions();
	}
	#getSectionFractions() {
		const { sizeTotal } = this;
		const results = [0];
		let sum = 0;
		for (const size of this.sizes) results.push((sum += size) / sizeTotal);
		return results;
	}
	getProgress(index, fractionInSection, pageFraction = 0) {
		const { sizes, sizePerLoc, sizePerTimeUnit, sizeTotal } = this;
		const sizeInSection = sizes[index] ?? 0;
		const size = sizes.slice(0, index).reduce((a, b) => a + b, 0) + fractionInSection * sizeInSection;
		const nextSize = size + pageFraction * sizeInSection;
		const remainingTotal = sizeTotal - size;
		const remainingSection = (1 - fractionInSection) * sizeInSection;
		return {
			fraction: nextSize / sizeTotal,
			section: {
				current: index,
				total: sizes.length
			},
			location: {
				current: Math.floor(size / sizePerLoc),
				next: Math.floor(nextSize / sizePerLoc),
				total: Math.ceil(sizeTotal / sizePerLoc)
			},
			time: {
				section: remainingSection / sizePerTimeUnit,
				total: remainingTotal / sizePerTimeUnit
			}
		};
	}
	getSection(fraction) {
		if (fraction <= 0) return [0, 0];
		if (fraction >= 1) return [this.sizes.length - 1, 1];
		fraction = fraction + Number.EPSILON;
		const { sizeTotal } = this;
		let index = this.sectionFractions.findIndex((x) => x > fraction) - 1;
		if (index < 0) return [0, 0];
		while (!this.sizes[index]) index++;
		const fractionInSection = (fraction - this.sectionFractions[index]) / (this.sizes[index] / sizeTotal);
		return [index, fractionInSection];
	}
};
// src/vendor/foliate/overlayer.js
var createSVGElement = (tag) => document.createElementNS("http://www.w3.org/2000/svg", tag);
var Overlayer = class {
	#svg = createSVGElement("svg");
	#map = /* @__PURE__ */ new Map();
	constructor() {
		Object.assign(this.#svg.style, {
			position: "absolute",
			top: "0",
			left: "0",
			width: "100%",
			height: "100%",
			pointerEvents: "none"
		});
	}
	get element() {
		return this.#svg;
	}
	add(key, range, draw, options) {
		if (this.#map.has(key)) this.remove(key);
		if (typeof range === "function") range = range(this.#svg.getRootNode());
		const rects = range.getClientRects();
		const element = draw(rects, options);
		this.#svg.append(element);
		this.#map.set(key, {
			range,
			draw,
			options,
			element,
			rects
		});
	}
	remove(key) {
		if (!this.#map.has(key)) return;
		this.#svg.removeChild(this.#map.get(key).element);
		this.#map.delete(key);
	}
	redraw() {
		for (const obj of this.#map.values()) {
			const { range, draw, options, element } = obj;
			this.#svg.removeChild(element);
			const rects = range.getClientRects();
			const el = draw(rects, options);
			this.#svg.append(el);
			obj.element = el;
			obj.rects = rects;
		}
	}
	hitTest({ x, y }) {
		const arr = Array.from(this.#map.entries());
		for (let i = arr.length - 1; i >= 0; i--) {
			const [key, obj] = arr[i];
			for (const { left, top, right, bottom } of obj.rects) if (top <= y && left <= x && bottom > y && right > x) return [key, obj.range];
		}
		return [];
	}
	static underline(rects, options = {}) {
		const { color = "red", width: strokeWidth = 2, writingMode } = options;
		const g = createSVGElement("g");
		g.setAttribute("fill", color);
		if (writingMode === "vertical-rl" || writingMode === "vertical-lr") for (const { right, top, height } of rects) {
			const el = createSVGElement("rect");
			el.setAttribute("x", right - strokeWidth);
			el.setAttribute("y", top);
			el.setAttribute("height", height);
			el.setAttribute("width", strokeWidth);
			g.append(el);
		}
		else for (const { left, bottom, width } of rects) {
			const el = createSVGElement("rect");
			el.setAttribute("x", left);
			el.setAttribute("y", bottom - strokeWidth);
			el.setAttribute("height", strokeWidth);
			el.setAttribute("width", width);
			g.append(el);
		}
		return g;
	}
	static strikethrough(rects, options = {}) {
		const { color = "red", width: strokeWidth = 2, writingMode } = options;
		const g = createSVGElement("g");
		g.setAttribute("fill", color);
		if (writingMode === "vertical-rl" || writingMode === "vertical-lr") for (const { right, left, top, height } of rects) {
			const el = createSVGElement("rect");
			el.setAttribute("x", (right + left) / 2);
			el.setAttribute("y", top);
			el.setAttribute("height", height);
			el.setAttribute("width", strokeWidth);
			g.append(el);
		}
		else for (const { left, top, bottom, width } of rects) {
			const el = createSVGElement("rect");
			el.setAttribute("x", left);
			el.setAttribute("y", (top + bottom) / 2);
			el.setAttribute("height", strokeWidth);
			el.setAttribute("width", width);
			g.append(el);
		}
		return g;
	}
	static squiggly(rects, options = {}) {
		const { color = "red", width: strokeWidth = 2, writingMode } = options;
		const g = createSVGElement("g");
		g.setAttribute("fill", "none");
		g.setAttribute("stroke", color);
		g.setAttribute("stroke-width", strokeWidth);
		const block = strokeWidth * 1.5;
		if (writingMode === "vertical-rl" || writingMode === "vertical-lr") for (const { right, top, height } of rects) {
			const el = createSVGElement("path");
			const n = Math.round(height / block / 1.5);
			const inline = height / n;
			const ls = Array.from({ length: n }, (_, i) => `l${i % 2 ? -block : block} ${inline}`).join("");
			el.setAttribute("d", `M${right} ${top}${ls}`);
			g.append(el);
		}
		else for (const { left, bottom, width } of rects) {
			const el = createSVGElement("path");
			const n = Math.round(width / block / 1.5);
			const inline = width / n;
			const ls = Array.from({ length: n }, (_, i) => `l${inline} ${i % 2 ? block : -block}`).join("");
			el.setAttribute("d", `M${left} ${bottom}${ls}`);
			g.append(el);
		}
		return g;
	}
	static highlight(rects, options = {}) {
		const { color = "red" } = options;
		const g = createSVGElement("g");
		g.setAttribute("fill", color);
		g.style.opacity = "var(--overlayer-highlight-opacity, .3)";
		g.style.mixBlendMode = "var(--overlayer-highlight-blend-mode, normal)";
		for (const { left, top, height, width } of rects) {
			const el = createSVGElement("rect");
			el.setAttribute("x", left);
			el.setAttribute("y", top);
			el.setAttribute("height", height);
			el.setAttribute("width", width);
			g.append(el);
		}
		return g;
	}
	static outline(rects, options = {}) {
		const { color = "red", width: strokeWidth = 3, radius = 3 } = options;
		const g = createSVGElement("g");
		g.setAttribute("fill", "none");
		g.setAttribute("stroke", color);
		g.setAttribute("stroke-width", strokeWidth);
		for (const { left, top, height, width } of rects) {
			const el = createSVGElement("rect");
			el.setAttribute("x", left);
			el.setAttribute("y", top);
			el.setAttribute("height", height);
			el.setAttribute("width", width);
			el.setAttribute("rx", radius);
			g.append(el);
		}
		return g;
	}
	static copyImage([rect], options = {}) {
		const { src } = options;
		const image = createSVGElement("image");
		const { left, top, height, width } = rect;
		image.setAttribute("href", src);
		image.setAttribute("x", left);
		image.setAttribute("y", top);
		image.setAttribute("height", height);
		image.setAttribute("width", width);
		return image;
	}
};
// src/vendor/foliate/text-walker.js
var walkRange = (range, walker) => {
	const nodes = [];
	for (let node = walker.currentNode; node; node = walker.nextNode()) {
		const compare = range.comparePoint(node, 0);
		if (compare === 0) nodes.push(node);
		else if (compare > 0) break;
	}
	return nodes;
};
var walkDocument = (_, walker) => {
	const nodes = [];
	for (let node = walker.nextNode(); node; node = walker.nextNode()) nodes.push(node);
	return nodes;
};
var filter = NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT | NodeFilter.SHOW_CDATA_SECTION;
var acceptNode = (node) => {
	if (node.nodeType === 1) {
		const name = node.tagName.toLowerCase();
		if (name === "script" || name === "style") return NodeFilter.FILTER_REJECT;
		return NodeFilter.FILTER_SKIP;
	}
	return NodeFilter.FILTER_ACCEPT;
};
var textWalker = function* (x, func, filterFunc) {
	const root = x.commonAncestorContainer ?? x.body ?? x;
	const walker = document.createTreeWalker(root, filter, { acceptNode: filterFunc || acceptNode });
	const nodes = (x.commonAncestorContainer ? walkRange : walkDocument)(x, walker);
	const strs = nodes.map((node) => node.nodeValue ?? "");
	const makeRange = (startIndex, startOffset, endIndex, endOffset) => {
		const range = document.createRange();
		range.setStart(nodes[startIndex], startOffset);
		range.setEnd(nodes[endIndex], endOffset);
		return range;
	};
	for (const match of func(strs, makeRange)) yield match;
};
// \0vite/preload-helper.js
var scriptRel = /* @__PURE__ */ (function detectScriptRel() {
	const relList = typeof document !== "undefined" && document.createElement("link").relList;
	return relList && relList.supports && relList.supports("modulepreload") ? "modulepreload" : "preload";
})();
var assetsURL = function(dep, importerUrl) {
	return new URL(dep, importerUrl).href;
};
var seen = {};
var failedCssLinks = {};
var isCssPreloadUrl = function isCssPreloadUrl(url) {
	return url.pathname.endsWith(".css");
};
var preloadOnce = function preloadOnce(seen, href, preload) {
	if (href in seen) return seen[href];
	const promise = preload();
	if (!promise) {
		seen[href] = void 0;
		return;
	}
	const preloadPromise = promise.then(() => {
		seen[href] = void 0;
	}, (err) => {
		delete seen[href];
		throw err;
	});
	seen[href] = preloadPromise;
	return preloadPromise;
};
var __vitePreload = function preload(baseModule, deps, importerUrl) {
	let promise = Promise.resolve();
	if (deps && deps.length > 0) {
		let preloadedHrefs;
		const cspNonceMeta = document.querySelector("meta[property=csp-nonce]");
		const cspNonce = cspNonceMeta?.nonce || cspNonceMeta?.getAttribute("nonce");
		function allSettled(promises) {
			return Promise.all(promises.map((p) => Promise.resolve(p).then((value) => ({
				status: "fulfilled",
				value
			}), (reason) => ({
				status: "rejected",
				reason
			}))));
		}
		function importMetaResolve(specifier) {
			if (import.meta.resolve) return new URL(import.meta.resolve(specifier));
			return new URL(
				specifier,
				/** #__KEEP__ */
				import.meta.url
			);
		}
		promise = allSettled(deps.map((depString) => {
			depString = assetsURL(depString, importerUrl);
			const dep = importMetaResolve(depString);
			const isCss = isCssPreloadUrl(dep);
			return preloadOnce(seen, dep.href, () => {
				if (preloadedHrefs === void 0) {
					preloadedHrefs = {
						all: /* @__PURE__ */ new Set(),
						styles: /* @__PURE__ */ new Set()
					};
					const links = document.getElementsByTagName("link");
					for (let i = links.length - 1; i >= 0; i--) {
						const link = links[i];
						preloadedHrefs.all.add(link.href);
						if (link.rel === "stylesheet") preloadedHrefs.styles.add(link.href);
					}
				}
				const preloadedHrefSet = isCss ? preloadedHrefs.styles : preloadedHrefs.all;
				const failedCssLink = isCss ? failedCssLinks[dep.href] : void 0;
				if (!failedCssLink && preloadedHrefSet.has(dep.href)) return;
				const link = document.createElement("link");
				link.rel = isCss ? "stylesheet" : scriptRel;
				if (!isCss) link.as = "script";
				link.crossOrigin = "";
				link.href = dep.href;
				if (cspNonce) link.setAttribute("nonce", cspNonce);
				if (failedCssLink) delete failedCssLinks[dep.href];
				if (failedCssLink?.isConnected) failedCssLink.replaceWith(link);
				else document.head.appendChild(link);
				if (isCss) return new Promise((res, rej) => {
					const handleSettle = (e) => {
						link.removeEventListener("load", handleSettle);
						link.removeEventListener("error", handleSettle);
						if (e.type === "error") {
							failedCssLinks[dep.href] = link;
							rej(/* @__PURE__ */ new Error(`Unable to preload CSS for ${dep}`));
						} else res(e);
					};
					link.addEventListener("load", handleSettle);
					link.addEventListener("error", handleSettle);
				});
			});
		}).filter((p) => p !== void 0));
	}
	function handlePreloadError(err) {
		const e = new Event("vite:preloadError", { cancelable: true });
		e.payload = err;
		window.dispatchEvent(e);
		if (!e.defaultPrevented) throw err;
	}
	return promise.then((res) => {
		for (const item of res || []) {
			if (item.status !== "rejected") continue;
			handlePreloadError(item.reason);
		}
		return baseModule().catch(handlePreloadError);
	});
};
// src/vendor/foliate/view.js
var SEARCH_PREFIX = "foliate-search:";
var isZip = async (file) => {
	const arr = new Uint8Array(await file.slice(0, 4).arrayBuffer());
	return arr[0] === 80 && arr[1] === 75 && arr[2] === 3 && arr[3] === 4;
};
var isPDF = async (file) => {
	const arr = new Uint8Array(await file.slice(0, 5).arrayBuffer());
	return arr[0] === 37 && arr[1] === 80 && arr[2] === 68 && arr[3] === 70 && arr[4] === 45;
};
var isCBZ = ({ name, type }) => type === "application/vnd.comicbook+zip" || name.endsWith(".cbz");
var isFB2 = ({ name, type }) => type === "application/x-fictionbook+xml" || name.endsWith(".fb2");
var isFBZ = ({ name, type }) => type === "application/x-zip-compressed-fb2" || name.endsWith(".fb2.zip") || name.endsWith(".fbz");
var makeZipLoader = async (file) => {
	const { configure, ZipReader, BlobReader, TextWriter, BlobWriter } = await __vitePreload(async () => {
		const { configure, ZipReader, BlobReader, TextWriter, BlobWriter } = await import("./zip-DVxC8onc.js");
		return {
			configure,
			ZipReader,
			BlobReader,
			TextWriter,
			BlobWriter
		};
	}, [], import.meta.url);
	configure({ useWebWorkers: false });
	const entries = await new ZipReader(new BlobReader(file)).getEntries();
	const map = new Map(entries.map((entry) => [entry.filename, entry]));
	const load = (f) => (name, ...args) => map.has(name) ? f(map.get(name), ...args) : null;
	const loadText = load((entry) => entry.getData(new TextWriter()));
	const loadBlob = load((entry, type) => entry.getData(new BlobWriter(type)));
	const getSize = (name) => map.get(name)?.uncompressedSize ?? 0;
	return {
		entries,
		loadText,
		loadBlob,
		getSize
	};
};
var getFileEntries = async (entry) => entry.isFile ? entry : (await Promise.all(Array.from(await new Promise((resolve, reject) => entry.createReader().readEntries((entries) => resolve(entries), (error) => reject(error))), getFileEntries))).flat();
var makeDirectoryLoader = async (entry) => {
	const entries = await getFileEntries(entry);
	const files = await Promise.all(entries.map((entry) => new Promise((resolve, reject) => entry.file((file) => resolve([file, entry.fullPath]), (error) => reject(error)))));
	const map = new Map(files.map(([file, path]) => [path.replace(entry.fullPath + "/", ""), file]));
	const decoder = new TextDecoder();
	const decode = (x) => x ? decoder.decode(x) : null;
	const getBuffer = (name) => map.get(name)?.arrayBuffer() ?? null;
	const loadText = async (name) => decode(await getBuffer(name));
	const loadBlob = (name) => map.get(name);
	const getSize = (name) => map.get(name)?.size ?? 0;
	return {
		loadText,
		loadBlob,
		getSize
	};
};
var ResponseError = class extends Error {};
var NotFoundError = class extends Error {};
var UnsupportedTypeError = class extends Error {};
var fetchFile = async (url) => {
	const res = await fetch(url);
	if (!res.ok) throw new ResponseError(`${res.status} ${res.statusText}`, { cause: res });
	return new File([await res.blob()], new URL(res.url).pathname);
};
var makeBook = async (file) => {
	if (typeof file === "string") file = await fetchFile(file);
	let book;
	if (file.isDirectory) {
		const loader = await makeDirectoryLoader(file);
		const { EPUB } = await __vitePreload(async () => {
			const { EPUB } = await import("./epub-DFzyEJCN.js");
			return { EPUB };
		}, [], import.meta.url);
		book = await new EPUB(loader).init();
	} else if (!file.size) throw new NotFoundError("File not found");
	else if (await isZip(file)) {
		const loader = await makeZipLoader(file);
		if (isCBZ(file)) {
			const { makeComicBook } = await __vitePreload(async () => {
				const { makeComicBook } = await import("./comic-book-DT2zq3RO.js");
				return { makeComicBook };
			}, [], import.meta.url);
			book = makeComicBook(loader, file);
		} else if (isFBZ(file)) {
			const { makeFB2 } = await __vitePreload(async () => {
				const { makeFB2 } = await import("./fb2-D_A5LMQh.js");
				return { makeFB2 };
			}, [], import.meta.url);
			const { entries } = loader;
			const entry = entries.find((entry) => entry.filename.endsWith(".fb2"));
			book = await makeFB2(await loader.loadBlob((entry ?? entries[0]).filename));
		} else {
			const { EPUB } = await __vitePreload(async () => {
				const { EPUB } = await import("./epub-DFzyEJCN.js");
				return { EPUB };
			}, [], import.meta.url);
			book = await new EPUB(loader).init();
		}
	} else if (await isPDF(file)) {
		const { makePDF } = await __vitePreload(async () => {
			const { makePDF } = await import("./pdf-BzMsbshz.js");
			return { makePDF };
		}, [], import.meta.url);
		book = await makePDF(file);
	} else {
		const { isMOBI, MOBI } = await __vitePreload(async () => {
			const { isMOBI, MOBI } = await import("./mobi-D_aKJKaA.js");
			return {
				isMOBI,
				MOBI
			};
		}, [], import.meta.url);
		if (await isMOBI(file)) book = await new MOBI({ unzlib: (await __vitePreload(() => import("./fflate-Dz8zu2iJ.js"), [], import.meta.url)).unzlibSync }).open(file);
		else if (isFB2(file)) {
			const { makeFB2 } = await __vitePreload(async () => {
				const { makeFB2 } = await import("./fb2-D_A5LMQh.js");
				return { makeFB2 };
			}, [], import.meta.url);
			book = await makeFB2(file);
		}
	}
	if (!book) throw new UnsupportedTypeError("File type not supported");
	return book;
};
var CursorAutohider = class CursorAutohider {
	#timeout;
	#el;
	#check;
	#state;
	constructor(el, check, state = {}) {
		this.#el = el;
		this.#check = check;
		this.#state = state;
		if (this.#state.hidden) this.hide();
		this.#el.addEventListener("mousemove", ({ screenX, screenY }) => {
			if (screenX === this.#state.x && screenY === this.#state.y) return;
			this.#state.x = screenX, this.#state.y = screenY;
			this.show();
			if (this.#timeout) clearTimeout(this.#timeout);
			if (check()) this.#timeout = setTimeout(this.hide.bind(this), 1e3);
		}, false);
	}
	cloneFor(el) {
		return new CursorAutohider(el, this.#check, this.#state);
	}
	hide() {
		this.#el.style.cursor = "none";
		this.#state.hidden = true;
	}
	show() {
		this.#el.style.removeProperty("cursor");
		this.#state.hidden = false;
	}
};
var History = class extends EventTarget {
	#arr = [];
	#index = -1;
	pushState(x) {
		const last = this.#arr[this.#index];
		if (last === x || last?.fraction && last.fraction === x.fraction) return;
		this.#arr[++this.#index] = x;
		this.#arr.length = this.#index + 1;
		this.dispatchEvent(new Event("index-change"));
	}
	replaceState(x) {
		const index = this.#index;
		this.#arr[index] = x;
	}
	back() {
		const index = this.#index;
		if (index <= 0) return;
		const detail = { state: this.#arr[index - 1] };
		this.#index = index - 1;
		this.dispatchEvent(new CustomEvent("popstate", { detail }));
		this.dispatchEvent(new Event("index-change"));
	}
	forward() {
		const index = this.#index;
		if (index >= this.#arr.length - 1) return;
		const detail = { state: this.#arr[index + 1] };
		this.#index = index + 1;
		this.dispatchEvent(new CustomEvent("popstate", { detail }));
		this.dispatchEvent(new Event("index-change"));
	}
	get canGoBack() {
		return this.#index > 0;
	}
	get canGoForward() {
		return this.#index < this.#arr.length - 1;
	}
	clear() {
		this.#arr = [];
		this.#index = -1;
	}
};
var languageInfo = (lang) => {
	if (!lang) return {};
	try {
		const canonical = Intl.getCanonicalLocales(lang)[0];
		const locale = new Intl.Locale(canonical);
		return {
			canonical,
			locale,
			isCJK: [
				"zh",
				"ja",
				"kr"
			].includes(locale.language),
			direction: (locale.getTextInfo?.() ?? locale.textInfo)?.direction
		};
	} catch (e) {
		console.warn(e);
		return {};
	}
};
var View = class extends HTMLElement {
	#root = this.attachShadow({ mode: "closed" });
	#sectionProgress;
	#tocProgress;
	#pageProgress;
	#searchResults = /* @__PURE__ */ new Map();
	#searchDraw;
	#searchDrawOptions;
	#cursorAutohider = new CursorAutohider(this, () => this.hasAttribute("autohide-cursor"));
	isFixedLayout = false;
	lastLocation;
	history = new History();
	constructor() {
		super();
		this.history.addEventListener("popstate", ({ detail }) => {
			const resolved = this.resolveNavigation(detail.state);
			this.renderer.goTo(resolved);
		});
	}
	async open(book) {
		if (typeof book === "string" || typeof book.arrayBuffer === "function" || book.isDirectory) book = await makeBook(book);
		this.book = book;
		this.language = languageInfo(book.metadata?.language);
		if (book.splitTOCHref && book.getTOCFragment) {
			const ids = book.sections.map((s) => s.id);
			this.#sectionProgress = new SectionProgress(book.sections, 1500, 1600);
			const splitHref = book.splitTOCHref.bind(book);
			const getFragment = book.getTOCFragment.bind(book);
			this.#tocProgress = new TOCProgress();
			await this.#tocProgress.init({
				toc: book.toc ?? [],
				ids,
				splitHref,
				getFragment
			});
			this.#pageProgress = new TOCProgress();
			await this.#pageProgress.init({
				toc: book.pageList ?? [],
				ids,
				splitHref,
				getFragment
			});
		}
		this.isFixedLayout = this.book.rendition?.layout === "pre-paginated";
		if (this.isFixedLayout) {
			await __vitePreload(() => import("./fixed-layout-Bl92TiDh.js"), [], import.meta.url);
			this.renderer = document.createElement("foliate-fxl");
		} else {
			await __vitePreload(() => import("./paginator-BQo_hryp.js"), [], import.meta.url);
			this.renderer = document.createElement("foliate-paginator");
		}
		this.renderer.setAttribute("exportparts", "head,foot,filter");
		this.renderer.addEventListener("load", (e) => this.#onLoad(e.detail));
		this.renderer.addEventListener("relocate", (e) => this.#onRelocate(e.detail));
		this.renderer.addEventListener("create-overlayer", (e) => e.detail.attach(this.#createOverlayer(e.detail)));
		this.renderer.open(book);
		this.#root.append(this.renderer);
		if (book.sections.some((section) => section.mediaOverlay)) {
			const activeClass = book.media.activeClass;
			const playbackActiveClass = book.media.playbackActiveClass;
			this.mediaOverlay = book.getMediaOverlay();
			let lastActive;
			this.mediaOverlay.addEventListener("highlight", (e) => {
				const resolved = this.resolveNavigation(e.detail.text);
				this.renderer.goTo(resolved).then(() => {
					const { doc } = this.renderer.getContents().find((x) => x.index = resolved.index);
					const el = resolved.anchor(doc);
					el.classList.add(activeClass);
					if (playbackActiveClass) el.ownerDocument.documentElement.classList.add(playbackActiveClass);
					lastActive = new WeakRef(el);
				});
			});
			this.mediaOverlay.addEventListener("unhighlight", () => {
				const el = lastActive?.deref();
				if (el) {
					el.classList.remove(activeClass);
					if (playbackActiveClass) el.ownerDocument.documentElement.classList.remove(playbackActiveClass);
				}
			});
		}
	}
	close() {
		this.renderer?.destroy();
		this.renderer?.remove();
		this.#sectionProgress = null;
		this.#tocProgress = null;
		this.#pageProgress = null;
		this.#searchResults = /* @__PURE__ */ new Map();
		this.lastLocation = null;
		this.history.clear();
		this.tts = null;
		this.mediaOverlay = null;
	}
	goToTextStart() {
		return this.goTo(this.book.landmarks?.find((m) => m.type.includes("bodymatter") || m.type.includes("text"))?.href ?? this.book.sections.findIndex((s) => s.linear !== "no"));
	}
	async init({ lastLocation, showTextStart }) {
		const resolved = lastLocation ? this.resolveNavigation(lastLocation) : null;
		if (resolved) {
			await this.renderer.goTo(resolved);
			this.history.pushState(lastLocation);
		} else if (showTextStart) await this.goToTextStart();
		else {
			this.history.pushState(0);
			await this.next();
		}
	}
	#emit(name, detail, cancelable) {
		return this.dispatchEvent(new CustomEvent(name, {
			detail,
			cancelable
		}));
	}
	#onRelocate({ reason, range, index, fraction, size }) {
		const progress = this.#sectionProgress?.getProgress(index, fraction, size) ?? {};
		const tocItem = this.#tocProgress?.getProgress(index, range);
		const pageItem = this.#pageProgress?.getProgress(index, range);
		const cfi = this.getCFI(index, range);
		this.lastLocation = {
			...progress,
			tocItem,
			pageItem,
			cfi,
			range
		};
		if (reason === "snap" || reason === "page" || reason === "scroll") this.history.replaceState(cfi);
		this.#emit("relocate", this.lastLocation);
	}
	#onLoad({ doc, index }) {
		doc.documentElement.lang ||= this.language.canonical ?? "";
		if (!this.language.isCJK) doc.documentElement.dir ||= this.language.direction ?? "";
		this.#handleLinks(doc, index);
		this.#cursorAutohider.cloneFor(doc.documentElement);
		this.#emit("load", {
			doc,
			index
		});
	}
	#handleLinks(doc, index) {
		const { book } = this;
		const section = book.sections[index];
		doc.addEventListener("click", (e) => {
			const a = e.target.closest("a[*|href], area[href]");
			if (!a) return;
			e.preventDefault();
			const href_ = a.getAttribute("href") ?? a.getAttributeNS("http://www.w3.org/1999/xlink", "href");
			const href = section?.resolveHref?.(href_) ?? href_;
			if (book?.isExternal?.(href)) Promise.resolve(this.#emit("external-link", {
				a,
				href_
			}, true)).then((x) => x ? globalThis.open(href_, "_blank") : null).catch((e) => console.error(e));
			else Promise.resolve(this.#emit("link", {
				a,
				href
			}, true)).then((x) => x ? this.goTo(href) : null).catch((e) => console.error(e));
		});
	}
	async addAnnotation(annotation, remove) {
		const { value } = annotation;
		if (value.startsWith(SEARCH_PREFIX)) {
			const cfi = value.replace(SEARCH_PREFIX, "");
			const { index, anchor } = await this.resolveNavigation(cfi);
			const obj = this.#getOverlayer(index);
			if (obj) {
				const { overlayer, doc } = obj;
				if (remove) {
					overlayer.remove(value);
					return;
				}
				const range = doc ? anchor(doc) : anchor;
				overlayer.add(value, range, this.#searchDraw, this.#searchDrawOptions);
			}
			return;
		}
		const { index, anchor } = await this.resolveNavigation(value);
		const obj = this.#getOverlayer(index);
		if (obj) {
			const { overlayer, doc } = obj;
			overlayer.remove(value);
			if (!remove) {
				const range = doc ? anchor(doc) : anchor;
				const draw = (func, opts) => overlayer.add(value, range, func, opts);
				this.#emit("draw-annotation", {
					draw,
					annotation,
					doc,
					range
				});
			}
		}
		return {
			index,
			label: this.#tocProgress.getProgress(index)?.label ?? ""
		};
	}
	deleteAnnotation(annotation) {
		return this.addAnnotation(annotation, true);
	}
	#getOverlayer(index) {
		return this.renderer.getContents().find((x) => x.index === index && x.overlayer);
	}
	#createOverlayer({ doc, index }) {
		const overlayer = new Overlayer();
		doc.addEventListener("click", (e) => {
			const [value, range] = overlayer.hitTest(e);
			if (value && !value.startsWith(SEARCH_PREFIX)) this.#emit("show-annotation", {
				value,
				index,
				range
			});
		}, false);
		const list = this.#searchResults.get(index);
		if (list) for (const item of list) this.addAnnotation(item);
		this.#emit("create-overlay", { index });
		return overlayer;
	}
	async showAnnotation(annotation) {
		const { value } = annotation;
		const resolved = await this.goTo(value);
		if (resolved) {
			const { index, anchor } = resolved;
			const { doc } = this.#getOverlayer(index);
			const range = anchor(doc);
			this.#emit("show-annotation", {
				value,
				index,
				range
			});
		}
	}
	getCFI(index, range) {
		const baseCFI = this.book.sections[index].cfi ?? fake.fromIndex(index);
		if (!range) return baseCFI;
		return joinIndir(baseCFI, fromRange(range));
	}
	resolveCFI(cfi) {
		if (this.book.resolveCFI) return this.book.resolveCFI(cfi);
		else {
			const parts = parse(cfi);
			const index = fake.toIndex((parts.parent ?? parts).shift());
			const anchor = (doc) => toRange(doc, parts);
			return {
				index,
				anchor
			};
		}
	}
	resolveNavigation(target) {
		try {
			if (typeof target === "number") return { index: target };
			if (typeof target.fraction === "number") {
				const [index, anchor] = this.#sectionProgress.getSection(target.fraction);
				return {
					index,
					anchor
				};
			}
			if (isCFI.test(target)) return this.resolveCFI(target);
			return this.book.resolveHref(target);
		} catch (e) {
			console.error(e);
			console.error(`Could not resolve target ${target}`);
		}
	}
	async goTo(target) {
		const resolved = this.resolveNavigation(target);
		try {
			await this.renderer.goTo(resolved);
			this.history.pushState(target);
			return resolved;
		} catch (e) {
			console.error(e);
			console.error(`Could not go to ${target}`);
		}
	}
	async goToFraction(frac) {
		const [index, anchor] = this.#sectionProgress.getSection(frac);
		await this.renderer.goTo({
			index,
			anchor
		});
		this.history.pushState({ fraction: frac });
	}
	async select(target) {
		try {
			const obj = await this.resolveNavigation(target);
			await this.renderer.goTo({
				...obj,
				select: true
			});
			this.history.pushState(target);
		} catch (e) {
			console.error(e);
			console.error(`Could not go to ${target}`);
		}
	}
	deselect() {
		for (const { doc } of this.renderer.getContents()) doc.defaultView.getSelection().removeAllRanges();
	}
	getSectionFractions() {
		return (this.#sectionProgress?.sectionFractions ?? []).map((x) => x + Number.EPSILON);
	}
	getProgressOf(index, range) {
		return {
			tocItem: this.#tocProgress?.getProgress(index, range),
			pageItem: this.#pageProgress?.getProgress(index, range)
		};
	}
	async getTOCItemOf(target) {
		try {
			const { index, anchor } = await this.resolveNavigation(target);
			const doc = await this.book.sections[index].createDocument();
			const frag = anchor(doc);
			const isRange = frag instanceof Range;
			const range = isRange ? frag : doc.createRange();
			if (!isRange) range.selectNodeContents(frag);
			return this.#tocProgress.getProgress(index, range);
		} catch (e) {
			console.error(e);
			console.error(`Could not get ${target}`);
		}
	}
	async prev(distance) {
		await this.renderer.prev(distance);
	}
	async next(distance) {
		await this.renderer.next(distance);
	}
	goLeft() {
		return this.book.dir === "rtl" ? this.next() : this.prev();
	}
	goRight() {
		return this.book.dir === "rtl" ? this.prev() : this.next();
	}
	async *#searchSection(matcher, query, index) {
		const doc = await this.book.sections[index].createDocument();
		for (const { range, excerpt } of matcher(doc, query)) yield {
			cfi: this.getCFI(index, range),
			excerpt
		};
	}
	async *#searchBook(matcher, query) {
		const { sections } = this.book;
		for (const [index, { createDocument }] of sections.entries()) {
			if (!createDocument) continue;
			const doc = await createDocument();
			const subitems = Array.from(matcher(doc, query), ({ range, excerpt }) => ({
				cfi: this.getCFI(index, range),
				excerpt
			}));
			yield { progress: (index + 1) / sections.length };
			if (subitems.length) yield {
				index,
				subitems
			};
		}
	}
	async *search(opts) {
		this.clearSearch();
		this.#searchDraw = opts.draw ?? Overlayer.outline;
		this.#searchDrawOptions = opts.drawOptions;
		const { searchMatcher } = await __vitePreload(async () => {
			const { searchMatcher } = await import("./search-DFE6cruC.js");
			return { searchMatcher };
		}, [], import.meta.url);
		const { query, index } = opts;
		const matcher = searchMatcher(textWalker, {
			defaultLocale: this.language,
			...opts
		});
		const iter = index != null ? this.#searchSection(matcher, query, index) : this.#searchBook(matcher, query);
		const list = [];
		this.#searchResults.set(index, list);
		for await (const result of iter) if (result.subitems) {
			const list = result.subitems.map(({ cfi }) => ({ value: SEARCH_PREFIX + cfi }));
			this.#searchResults.set(result.index, list);
			for (const item of list) this.addAnnotation(item);
			yield {
				label: this.#tocProgress.getProgress(result.index)?.label ?? "",
				subitems: result.subitems
			};
		} else {
			if (result.cfi) {
				const item = { value: SEARCH_PREFIX + result.cfi };
				list.push(item);
				this.addAnnotation(item);
			}
			yield result;
		}
		yield "done";
	}
	clearSearch() {
		for (const list of this.#searchResults.values()) for (const item of list) this.deleteAnnotation(item);
		this.#searchResults.clear();
	}
	async initTTS(granularity = "word", highlight) {
		const doc = this.renderer.getContents()[0].doc;
		if (this.tts && this.tts.doc === doc) return;
		const { TTS } = await __vitePreload(async () => {
			const { TTS } = await import("./tts-hlQDMcZJ.js");
			return { TTS };
		}, [], import.meta.url);
		this.tts = new TTS(doc, textWalker, highlight || ((range) => this.renderer.scrollToAnchor(range, true)), granularity);
	}
	startMediaOverlay() {
		const { index } = this.renderer.getContents()[0];
		return this.mediaOverlay.start(index);
	}
};
customElements.define("foliate-view", View);
// src/reader/fb2text.ts
var DECL = /^\s*<\?xml[^>]*\?>/;
var UTF8_DECL = "<?xml version=\"1.0\" encoding=\"utf-8\"?>";
/** The FB2 as UTF-8 when it is not valid UTF-8 and declares no other encoding; else unchanged. */
async function fb2ToUtf8(file) {
	const buf = new Uint8Array(await file.arrayBuffer());
	if (buf[0] === 239 && buf[1] === 187 && buf[2] === 191) return file;
	try {
		new TextDecoder("utf-8", { fatal: true }).decode(buf);
		return file;
	} catch {}
	const head = new TextDecoder("latin1").decode(buf.subarray(0, 200));
	const enc = /^\s*<\?xml[^>]*encoding\s*=\s*["']([A-Za-z0-9._-]+)["']/.exec(head)?.[1]?.toLowerCase();
	if (enc && enc !== "utf-8" && enc !== "utf8") return file;
	let text = new TextDecoder("windows-1251").decode(buf);
	text = DECL.test(text) ? text.replace(DECL, UTF8_DECL) : `${UTF8_DECL}\n${text}`;
	return new Blob([text], { type: "application/x-fictionbook+xml" });
}
/** The first .fb2 inside an .fb2.zip, or null. */
async function unzipFb2(zip) {
	const { configure, ZipReader, BlobReader, BlobWriter } = await __vitePreload(async () => {
		const { configure, ZipReader, BlobReader, BlobWriter } = await import("./zip-DVxC8onc.js");
		return {
			configure,
			ZipReader,
			BlobReader,
			BlobWriter
		};
	}, [], import.meta.url);
	configure({ useWebWorkers: false });
	const reader = new ZipReader(new BlobReader(zip));
	try {
		const entries = await reader.getEntries();
		const entry = entries.find((e) => !e.directory && e.filename.toLowerCase().endsWith(".fb2")) ?? entries.find((e) => !e.directory);
		return entry?.getData ? await entry.getData(new BlobWriter("application/x-fictionbook+xml")) : null;
	} finally {
		await reader.close();
	}
}
// src/reader/bookFile.ts
var ZIP = [
	80,
	75,
	3,
	4
];
/**
* The file name foliate needs: it tells FB2 from FB2.ZIP and MOBI from AZW3
* by name as well as by content. An FB2 that is a ZIP is a .fb2.zip.
*/
async function bookFileName(format, blob) {
	const head = new Uint8Array(await blob.slice(0, 4).arrayBuffer());
	const zip = ZIP.every((b, i) => head[i] === b);
	switch (format) {
		case "FB2": return zip ? "book.fb2.zip" : "book.fb2";
		case "MOBI": return "book.mobi";
		case "AZW3": return "book.azw3";
		default: return "book.epub";
	}
}
/** The downloaded reading file (EPUB, FB2, MOBI, AZW3) ready for foliate's makeBook. */
async function bookFile(format, downloaded) {
	let blob = downloaded;
	let name = await bookFileName(format, blob);
	if (format === "FB2") {
		const inner = name.endsWith(".zip") ? await unzipFb2(blob) : null;
		if (inner) [blob, name] = [inner, "book.fb2"];
		if (name === "book.fb2") blob = await fb2ToUtf8(blob);
	}
	return new File([blob], name, { type: blob.type });
}
// src/reader/highlights.ts
/** The highlight fill of each preset, drawn at the overlayer's 30 % over every page theme. */
var HIGHLIGHT_FILL = {
	yellow: "#ffd60a",
	green: "#30d158",
	blue: "#40a9ff",
	pink: "#ff6fae"
};
/** A range's box in the window (it lives in a section's iframe). */
function screenRect(range) {
	const r = range.getBoundingClientRect();
	const frame = range.startContainer.ownerDocument?.defaultView?.frameElement;
	const off = frame ? frame.getBoundingClientRect() : {
		left: 0,
		top: 0
	};
	return {
		x: r.left + off.left,
		y: r.top + off.top,
		width: r.width,
		height: r.height
	};
}
/** The selection in a section's document as a CFI range, or null when there is none. */
function readSelection(view, doc, index) {
	const sel = doc.getSelection();
	if (!sel || sel.isCollapsed || sel.rangeCount === 0) return null;
	const text = sel.toString().replace(/\s+/g, " ").trim();
	if (!text) return null;
	const range = sel.getRangeAt(0);
	try {
		return {
			cfi: view.getCFI(index, range),
			text,
			rect: screenRect(range)
		};
	} catch {
		return null;
	}
}
/**
* The highlights drawn in `view`, kept by annotation id. Foliate draws one
* overlay per CFI range: of several annotations on the same text the last
* in the list shows. `set` replaces the list (only what changed is
* redrawn); `onTap` hears a click on one (its id, locator and box).
*/
var HighlightLayer = class {
	#view;
	#drawn = /* @__PURE__ */ new Map();
	/** The highlight each drawn range shows (the last one on it). */
	#shown = /* @__PURE__ */ new Map();
	#off;
	/** When a highlight was last clicked (the reader's own tap handler skips that click). */
	tappedAt = 0;
	constructor(view, onTap) {
		this.#view = view;
		const draw = (e) => {
			const { draw, annotation } = e.detail;
			const h = this.#shown.get(annotation.value);
			const color = HIGHLIGHT_FILL[h?.color || "yellow"];
			draw(h?.note ? noteMark : Overlayer.highlight, { color });
		};
		const created = (e) => {
			const { index } = e.detail;
			for (const h of this.#shown.values()) if (sectionOf(view, h.locator) === index) this.#add(h);
		};
		const shown = (e) => {
			const { value, range } = e.detail;
			const h = this.#shown.get(value);
			if (!h) return;
			this.tappedAt = Date.now();
			onTap(h.id, value, range ? screenRect(range) : null);
		};
		view.addEventListener("draw-annotation", draw);
		view.addEventListener("create-overlay", created);
		view.addEventListener("show-annotation", shown);
		this.#off = () => {
			view.removeEventListener("draw-annotation", draw);
			view.removeEventListener("create-overlay", created);
			view.removeEventListener("show-annotation", shown);
		};
	}
	#add(h) {
		return this.#view.addAnnotation({ value: h.locator }).catch((e) => console.warn("highlight not drawn", h.locator, e));
	}
	set(list) {
		const ranges = list.filter((h) => h.locator.startsWith("epubcfi("));
		this.#drawn = new Map(ranges.map((h) => [h.id, h]));
		const shown = new Map(ranges.map((h) => [h.locator, h]));
		const before = this.#shown;
		this.#shown = shown;
		for (const [loc] of before) if (!shown.has(loc)) this.#view.deleteAnnotation({ value: loc }).catch(() => void 0);
		for (const [loc, h] of shown) {
			const old = before.get(loc);
			if (!old || old.id !== h.id || old.color !== h.color || !!old.note !== !!h.note) this.#add(h);
		}
	}
	/** The highlight drawn with this id (tests, taps). */
	has(id) {
		return this.#drawn.has(id);
	}
	/** The click that just happened landed on a highlight. */
	justTapped() {
		return Date.now() - this.tappedAt < 300;
	}
	destroy() {
		this.#off();
	}
};
/** A note: its highlight with a line under it. */
function noteMark(rects, options) {
	const g = Overlayer.highlight(rects, options);
	const line = Overlayer.underline(rects, {
		color: options.color,
		width: 2
	});
	line.style.opacity = "1";
	const both = document.createElementNS("http://www.w3.org/2000/svg", "g");
	both.append(g, line);
	return both;
}
/** The section a CFI is in, or -1. */
function sectionOf(view, cfi) {
	try {
		return view.resolveNavigation(cfi)?.index ?? -1;
	} catch {
		return -1;
	}
}
// src/reader/prefs.ts
var DEFAULT_PREFS = {
	fontScale: 1,
	theme: "original",
	font: "system",
	columns: "auto",
	margin: "normal"
};
var MIN_SCALE = .8;
var THEMES = {
	original: {
		label: "reader.theme.original",
		bg: "#ffffff",
		fg: "#1c1c1e",
		link: "#0a63c9",
		dark: false
	},
	paper: {
		label: "reader.theme.paper",
		bg: "#f8f1e3",
		fg: "#3b2f22",
		link: "#8a4f0e",
		dark: false
	},
	night: {
		label: "reader.theme.night",
		bg: "#000000",
		fg: "#d1d1d6",
		link: "#64a8ff",
		dark: true
	},
	quiet: {
		label: "reader.theme.quiet",
		bg: "#4a4a4d",
		fg: "#d4d4d6",
		link: "#9fc6ff",
		dark: true
	},
	bold: {
		label: "reader.theme.bold",
		bg: "#ffffff",
		fg: "#000000",
		link: "#0a63c9",
		dark: false
	},
	calm: {
		label: "reader.theme.calm",
		bg: "#ede0c8",
		fg: "#4a3a26",
		link: "#8a4f0e",
		dark: false
	},
	focus: {
		label: "reader.theme.focus",
		bg: "#fffbf0",
		fg: "#28241e",
		link: "#8a4f0e",
		dark: false
	}
};
/** Line heights of «Межстрочный интервал». */
var LINE_SPACINGS = {
	tight: 1.3,
	normal: 1.5,
	loose: 1.75
};
var FONTS = {
	system: {
		label: "reader.font.system",
		css: "-apple-system, BlinkMacSystemFont, \"Segoe UI\", Roboto, \"Helvetica Neue\", Arial, sans-serif"
	},
	georgia: {
		label: "reader.font.georgia",
		css: "Georgia, \"Times New Roman\", serif"
	},
	iowan: {
		label: "reader.font.iowan",
		css: "\"Iowan Old Style\", \"Palatino Linotype\", Palatino, Georgia, serif"
	}
};
var MARGINS = {
	narrow: {
		label: "reader.margin.narrow",
		gap: "4%"
	},
	normal: {
		label: "reader.margin.normal",
		gap: "7%"
	},
	wide: {
		label: "reader.margin.wide",
		gap: "12%"
	}
};
/** Rounds to the 10 % grid and keeps it in 80–200 %. */
function clampScale(v) {
	if (!Number.isFinite(v)) return DEFAULT_PREFS.fontScale;
	return Math.min(2, Math.max(MIN_SCALE, Math.round(v * 10) / 10));
}
/** Prefs from untrusted JSON (storage, the native app): unknown values fall back to the defaults. */
function normalizePrefs(raw) {
	if (!raw || typeof raw !== "object") return { ...DEFAULT_PREFS };
	const v = raw;
	return {
		fontScale: typeof v.fontScale === "number" ? clampScale(v.fontScale) : DEFAULT_PREFS.fontScale,
		theme: typeof v.theme === "string" && v.theme in THEMES ? v.theme : DEFAULT_PREFS.theme,
		font: typeof v.font === "string" && v.font in FONTS ? v.font : DEFAULT_PREFS.font,
		columns: v.columns === "one" || v.columns === "auto" ? v.columns : DEFAULT_PREFS.columns,
		margin: typeof v.margin === "string" && v.margin in MARGINS ? v.margin : DEFAULT_PREFS.margin,
		...typeof v.lineSpacing === "string" && v.lineSpacing in LINE_SPACINGS ? { lineSpacing: v.lineSpacing } : {},
		...typeof v.bold === "boolean" ? { bold: v.bold } : {},
		...typeof v.justify === "boolean" ? { justify: v.justify } : {}
	};
}
// src/reader/readerStyle.ts
/** The stylesheet foliate puts into every section of the book. */
/** `narrow`: a phone-width column, set ragged to avoid wide word gaps. */
function bookCss(p, narrow = false) {
	const t = THEMES[p.theme];
	const override = p.theme !== "original";
	const bold = p.bold || p.theme === "bold";
	const font = p.theme === "focus" && p.font === "system" ? FONTS.iowan : FONTS[p.font];
	const justify = p.justify ?? !narrow;
	return `
    @namespace epub "http://www.idpf.org/2007/ops";
    html {
      color-scheme: ${t.dark ? "dark" : "light"};
      background: ${t.bg} !important;
      color: ${t.fg} !important;
      font-size: ${Math.round(p.fontScale * 100)}% !important;
      -webkit-text-size-adjust: none;
      text-size-adjust: none;
    }
    body {
      background: transparent !important;
      color: inherit !important;
      font-family: ${font.css} !important;
    }
    ${override ? "body * { color: inherit !important; background-color: transparent !important; }" : ""}
    p, li, blockquote, dd, div, span, h1, h2, h3, h4, h5, h6, td, th {
      font-family: inherit !important;
    }
    p, li, blockquote, dd {
      line-height: ${LINE_SPACINGS[p.lineSpacing ?? "normal"]};
      text-align: ${justify ? "justify" : "start"};
      -webkit-hyphens: auto;
      hyphens: auto;
      hanging-punctuation: allow-end last;
      widows: 2;
      orphans: 2;
    }
    ${bold ? "p, li, blockquote, dd, div, span, td, th, a { font-weight: 600 !important; } b, strong, h1, h2, h3, h4, h5, h6 { font-weight: 800 !important; }" : ""}
    [align="left"] { text-align: left; }
    [align="right"] { text-align: right; }
    [align="center"] { text-align: center; }
    a:link, a:visited { color: ${t.link} !important; }
    pre { white-space: pre-wrap !important; }
    img, svg { max-width: 100%; height: auto; }
    ::selection { background: ${t.dark ? "rgba(10, 132, 255, 0.45)" : "rgba(0, 122, 255, 0.25)"}; }
  `;
}
/** Puts the prefs on foliate's paginator. `compact`: a phone-width window. */
function applyReaderStyle(r, p, o) {
	r.setAttribute("gap", MARGINS[p.margin].gap);
	r.setAttribute("margin", o.compact ? "56px" : "64px");
	r.setAttribute("max-inline-size", "680px");
	r.setAttribute("max-column-count", p.columns === "one" ? "1" : "2");
	r.toggleAttribute("animated", !o.reduceMotion);
	r.setStyles(bookCss(p, o.compact));
}
// src/reader/sanitize.ts
var MARKUP = /^(application\/xhtml\+xml|text\/html|image\/svg\+xml)/i;
var XHTML_NS = "http://www.w3.org/1999/xhtml";
/**
* The policy every section document gets on top of the app's: no scripts,
* no plugins, no frames, and no remote images or fonts (a tracking pixel
* would tell a stranger that the book was opened, and from where).
*/
var FRAME_CSP = "default-src 'none'; script-src 'none'; object-src 'none'; frame-src 'none'; img-src 'self' blob: data:; media-src 'self' blob: data:; style-src 'self' 'unsafe-inline' blob: data:; font-src 'self' blob: data:; base-uri 'none'; form-action 'none'";
/** «text/html; charset=utf-8» → «text/html». */
var baseType = (type) => (type || "").split(";")[0].trim().toLowerCase();
/** Markup types sanitized here, by the exact type the section is then given. */
function markupKind(base) {
	if (base === "text/html") return "text/html";
	if (base === "image/svg+xml") return "image/svg+xml";
	if (base === "application/xhtml+xml" || base === "application/xml" || base === "text/xml" || base.endsWith("+xml")) return "application/xhtml+xml";
	return null;
}
/** Book resources that may load at all: media, fonts, CSS, plain text and markup this file sanitizes. */
function allowedType(type) {
	const b = baseType(type);
	if (b === "") return true;
	if (/^(image|audio|video|font)\//.test(b)) return true;
	if (b === "text/css" || b === "text/plain") return true;
	if (/^application\/(x-)?font-|^application\/vnd\.ms-opentype$/.test(b)) return true;
	return markupKind(b) !== null;
}
var URL_ATTRS = [
	"href",
	"src",
	"xlink:href",
	"action",
	"formaction",
	"data",
	"poster"
];
function addFramePolicy(doc) {
	const root = doc.documentElement;
	if (!root || root.localName !== "html") return;
	const ns = root.namespaceURI || XHTML_NS;
	let head = Array.from(root.children).find((c) => c.localName === "head");
	if (!head) {
		head = doc.createElementNS(ns, "head");
		root.insertBefore(head, root.firstChild);
	}
	const meta = doc.createElementNS(ns, "meta");
	meta.setAttribute("http-equiv", "Content-Security-Policy");
	meta.setAttribute("content", FRAME_CSP);
	head.insertBefore(meta, head.firstChild);
}
function cleanDoc(doc) {
	for (const el of Array.from(doc.querySelectorAll("script, iframe, object, embed, frame, frameset, base"))) el.remove();
	for (const el of Array.from(doc.querySelectorAll("meta[http-equiv]"))) el.remove();
	for (const el of Array.from(doc.getElementsByTagName("*"))) for (const a of Array.from(el.attributes)) {
		const name = a.name.toLowerCase();
		if (name.startsWith("on")) el.removeAttribute(a.name);
		else if (URL_ATTRS.includes(name) && /^\s*(javascript|vbscript|data:text\/html)/i.test(a.value)) el.removeAttribute(a.name);
	}
}
/** Last resort for markup the parser rejects. */
function scrub(text) {
	const out = text.replace(/<script\b[\s\S]*?<\/script\s*>/gi, "").replace(/<script\b[^>]*\/?>/gi, "").replace(/<(iframe|object|embed|frame|frameset|base)\b[\s\S]*?(<\/\1\s*>|\/>)/gi, "").replace(/\son[a-z]+\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)/gi, "").replace(/(href|src)\s*=\s*(["'])\s*javascript:[^"']*\2/gi, "$1=\"#\"").replace(/<meta\b[^>]*http-equiv[^>]*>/gi, "");
	const meta = `<meta http-equiv="Content-Security-Policy" content="${FRAME_CSP}"/>`;
	return /<head\b[^>]*>/i.test(out) ? out.replace(/<head\b[^>]*>/i, (h) => h + meta) : out.replace(/<html\b[^>]*>/i, (h) => `${h}<head>${meta}</head>`);
}
/** Returns the markup without scripts; other types pass through. */
function sanitizeMarkup(text, type) {
	const kind = markupKind(baseType(type));
	if (!kind || !MARKUP.test(kind)) return text;
	const mime = kind;
	try {
		const doc = new DOMParser().parseFromString(text, mime);
		if (mime !== "text/html" && doc.getElementsByTagName("parsererror").length) return scrub(text);
		cleanDoc(doc);
		addFramePolicy(doc);
		if (mime === "text/html") return (doc.doctype ? "<!DOCTYPE html>\n" : "") + doc.documentElement.outerHTML;
		const out = new XMLSerializer().serializeToString(doc);
		const decl = /^\s*<\?xml[^>]*\?>/.exec(text)?.[0];
		return decl && !out.startsWith("<?xml") ? `${decl}\n${out}` : out;
	} catch {
		return scrub(text);
	}
}
/**
* FB2 and old MOBI books build their sections without the hooks: each section
* is read back from its blob: URL and shown from a sanitized copy. Search and
* positions use createDocument, which stays as it is (the policy goes into
* <head>, so nothing in the body moves).
*/
function guardSections(book) {
	const urls = [];
	for (const section of book.sections ?? []) {
		const load = section.load;
		if (!load || !section.createDocument) continue;
		let safe = null;
		const make = async () => {
			const blob = await (await fetch(await load())).blob();
			const url = URL.createObjectURL(new Blob([sanitizeMarkup(await blob.text(), blob.type)], { type: blob.type }));
			urls.push(url);
			return url;
		};
		section.load = () => safe ??= make().catch((err) => {
			safe = null;
			throw err;
		});
	}
	const destroy = book.destroy?.bind(book);
	book.destroy = () => {
		for (const url of urls) URL.revokeObjectURL(url);
		destroy?.();
	};
}
/** Puts both walls around a foliate book: through its transformTarget (EPUB, AZW3), else section by section (FB2, MOBI). */
function guardBook(book) {
	const t = book.transformTarget;
	if (!t) return guardSections(book);
	t.addEventListener("load", (e) => {
		const d = e.detail;
		if (d.isScript || !allowedType(d.type ?? "")) d.allow = false;
	});
	t.addEventListener("data", (e) => {
		const d = e.detail;
		const prev = d.data;
		const result = Promise.all([Promise.resolve(prev), Promise.resolve(d.type)]).then(async ([data, type]) => {
			const base = baseType(type);
			let kind = markupKind(base);
			const blob = typeof Blob !== "undefined" && data instanceof Blob ? data : null;
			if (blob && !kind && base === "") {
				const head = (await blob.slice(0, 512).text()).replace(/^\uFEFF/, "").trimStart();
				if (head.startsWith("<") && !/^<svg\b/i.test(head)) kind = "text/html";
			}
			if (!kind) return {
				data,
				type
			};
			const text = typeof data === "string" ? data : blob ? await blob.text() : null;
			if (text === null) return {
				data,
				type
			};
			return {
				data: sanitizeMarkup(text, kind),
				type: kind
			};
		});
		d.data = result.then((r) => r.data);
		d.type = result.then((r) => r.type);
	});
}
// src/reader/native/screenPages.ts
var ScreenPageCounter = class {
	key = "";
	/** The text pages of each section laid out in this layout (its latest count: fonts and styles can arrive after the first). */
	learned = /* @__PURE__ */ new Map();
	/** Bytes a page holds; recomputed when the reader enters a section or a section's count changes, so the total stays put while paging. */
	perPage = 0;
	perPageSection = -1;
	/** A layout change (size, prefs) re-paginates: what was learned no longer holds. */
	layout(key) {
		if (key === this.key) return;
		this.key = key;
		this.learned.clear();
		this.perPage = 0;
		this.perPageSection = -1;
	}
	/**
	* The page on screen. `sizes` are the sections' sizes as foliate weighs
	* them (0 for non-linear ones). Nil when the section has no pages yet
	* (scrolled mode, a section still laying out) or the book has no sizes.
	*/
	count(s, sizes) {
		if (!(s.pages >= 1) || !Number.isFinite(s.page)) return null;
		const page = Math.min(s.pages, Math.max(1, Math.round(s.page)));
		const chapterLeft = s.pages - page;
		const size = sizes[s.index] ?? 0;
		if (size > 0 && s.pages >= 2 && this.learned.get(s.index)?.pages !== s.pages) {
			this.learned.set(s.index, {
				size,
				pages: s.pages
			});
			this.perPageSection = -1;
		}
		if (this.perPageSection !== s.index || !(this.perPage > 0)) {
			let bytes = 0;
			let pages = 0;
			for (const l of this.learned.values()) {
				bytes += l.size;
				pages += l.pages;
			}
			const perPage = pages > 0 ? bytes / pages : size > 0 ? size / s.pages : 0;
			if (perPage > 0) {
				this.perPage = perPage;
				this.perPageSection = s.index;
			}
		}
		const total = sizes.reduce((a, b) => a + b, 0);
		if (!(this.perPage > 0) || !(total > 0)) return null;
		const before = sizes.slice(0, s.index).reduce((a, b) => a + b, 0);
		const start = Math.round(before / this.perPage);
		const current = start + page;
		return {
			page: current,
			pages: Math.max(Math.round(total / this.perPage), start + s.pages, current),
			chapterLeft
		};
	}
};
/** The sizes foliate's progress uses: linear sections with a size, 0 for the rest. */
function sectionSizes(sections) {
	return sections.map((s) => s.linear !== "no" && typeof s.size === "number" && s.size > 0 ? s.size : 0);
}
// src/reader/native/protocol.ts
var appLang = null;
/** The app's interface language for the words this bundle shows (null: follow the web view's languages). */
function setNativeLanguage(lang) {
	appLang = lang;
}
function untitled() {
	return (appLang ?? (typeof navigator === "undefined" ? [] : navigator.languages ?? [navigator.language]).map((l) => (l ?? "").toLowerCase().split(/[-_]/)[0]).find((l) => l === "ru" || l === "en")) === "ru" ? "Без названия" : "Untitled";
}
/**
* Where the reader is: the page's range CFI, the fraction, the chapter, the
* page on screen (screenPages.ts: of the book's estimated `pages`, and the
* pages left in the section) and the bookmarks on it. Foliate's own
* `location` is not used: its units are 1500 bytes of markup, not pages.
*/
function relocateMessage(d, bookmarks = [], screen = null) {
	const msg = {
		type: "relocate",
		cfi: d.cfi,
		fraction: Number.isFinite(d.fraction) ? d.fraction : 0,
		chapter: d.tocItem?.label?.trim() ?? ""
	};
	if (screen && screen.pages > 0) {
		msg.page = Math.min(screen.pages, Math.max(1, screen.page));
		msg.pages = screen.pages;
		msg.chapterLeft = Math.max(0, screen.chapterLeft);
	}
	const marks = marksOnPage(d.cfi, bookmarks);
	if (marks.length) msg.marks = marks;
	return msg;
}
/**
* The bookmarks (CFI points) on a page: from its start up to, not including,
* its end (a mark at a page start can equal the previous page's end after a
* re-layout; it belongs to the later page). A one-point range holds its point.
*/
function marksOnPage(range, bookmarks) {
	if (!bookmarks.length || !range) return [];
	try {
		const start = collapse(range);
		const end = collapse(range, true);
		return bookmarks.filter((m) => {
			try {
				return compare(m, start) === 0 || compare(m, start) > 0 && compare(m, end) < 0;
			} catch {
				return false;
			}
		});
	} catch {
		return [];
	}
}
/** `vault.setBookmarks`' argument: the CFI strings, anything else dropped. */
function parseBookmarks(raw) {
	return Array.isArray(raw) ? raw.filter((m) => typeof m === "string" && m.startsWith("epubcfi(")) : [];
}
var COLORS = [
	"yellow",
	"green",
	"blue",
	"pink"
];
/** `vault.setHighlights`' argument: {id, locator (a CFI range), color, note}; anything else dropped. */
function parseHighlights(raw) {
	if (!Array.isArray(raw)) return [];
	const out = [];
	for (const v of raw) {
		if (!v || typeof v !== "object") continue;
		const h = v;
		if (typeof h.locator !== "string" || !h.locator.startsWith("epubcfi(")) continue;
		const color = typeof h.color === "string" && COLORS.includes(h.color) ? h.color : "yellow";
		out.push({
			id: typeof h.id === "string" ? h.id : h.locator,
			locator: h.locator,
			color,
			note: h.note === true
		});
	}
	return out;
}
/** A rectangle with whole pixels (the app lays its menu out by it). */
var roundRect = (r) => ({
	x: Math.round(r.x),
	y: Math.round(r.y),
	width: Math.round(r.width),
	height: Math.round(r.height)
});
/** The table of contents, flat with depths (the web panel's rule, EpubReader flattenToc). */
function tocMessage(toc) {
	const items = [];
	const walk = (list, depth) => {
		for (const it of list ?? []) {
			items.push({
				label: (it.label ?? "").trim() || untitled(),
				href: it.href,
				depth
			});
			if (it.subitems?.length) walk(it.subitems, depth + 1);
		}
	};
	walk(toc, 0);
	return {
		type: "toc",
		items
	};
}
function searchMessage(results, done) {
	return {
		type: "search",
		results: results.map((r) => ({
			cfi: r.cfi,
			excerpt: {
				pre: r.excerpt.pre,
				match: r.excerpt.match,
				post: r.excerpt.post
			}
		})),
		done
	};
}
/** Validates `vault.open`'s argument; throws without a url. */
function parseOpen(raw) {
	const v = raw && typeof raw === "object" ? raw : {};
	if (typeof v.url !== "string" || !v.url) throw new Error("vault.open: missing url");
	return {
		url: v.url,
		format: typeof v.format === "string" && v.format ? v.format.toUpperCase() : "EPUB",
		locator: typeof v.locator === "string" && v.locator ? v.locator : null,
		prefs: normalizePrefs(v.prefs),
		...v.lang === "ru" || v.lang === "en" ? { lang: v.lang } : {}
	};
}
/**
* A tap at window x, like Apple Books: only the edges turn the page (a
* quarter of a phone's width, a fifth of a wider window, so in a two-page
* spread the outer edges of the spread); everything between, the middle of
* each column included, shows or hides the panels.
*/
function tapZone(x, width) {
	const edge = Math.max(44, width * (width < 700 ? .25 : .2));
	if (x < edge) return "left";
	if (x > width - edge) return "right";
	return "center";
}
/** The page turn a key asks for (the web reader's keys, EpubReader pageKey); null for other keys and shortcuts. */
function pageTurn(e) {
	if (e.altKey || e.ctrlKey || e.metaKey) return null;
	switch (e.key) {
		case "ArrowLeft": return "left";
		case "ArrowRight": return "right";
		case "PageUp": return "prev";
		case "PageDown": return "next";
		case " ": return e.shiftKey ? "prev" : "next";
	}
	return null;
}
/** Sends a message to the app (a no-op outside a WKWebView). */
function post(msg) {
	window.webkit?.messageHandlers?.vault?.postMessage(msg);
}
// src/reader/native/main.ts
var MAX_HITS = 300;
var view = null;
var prefs = { ...DEFAULT_PREFS };
var opening = 0;
var searchRun = 0;
/** The book's bookmarks (CFI points): a relocate names the ones on the page. */
var bookmarks = [];
/** The book's highlights and notes, drawn in the open view. */
var highlights = [];
var layer = null;
/** The document with the selection the app was told about. */
var selectedIn = null;
/** The book's screen pages (re-learned for every layout). */
var screenPages = new ScreenPageCounter();
/** The page on screen in screen pages; nil in scrolled mode or before the section has laid out. */
function screenPage(v, d) {
	const r = v.renderer;
	const index = d.section?.current;
	if (!r || r.scrolled || typeof index !== "number") return null;
	screenPages.layout(`${window.innerWidth}x${window.innerHeight}|${JSON.stringify(prefs)}`);
	return screenPages.count({
		index,
		page: r.page,
		pages: r.pages - 2
	}, sectionSizes(v.book.sections));
}
var compact = () => window.matchMedia("(max-width: 699px)").matches;
var reduceMotion = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;
function applyPrefs() {
	document.documentElement.style.background = THEMES[prefs.theme].bg;
	document.body.style.background = THEMES[prefs.theme].bg;
	if (view?.renderer) applyReaderStyle(view.renderer, prefs, {
		compact: compact(),
		reduceMotion: reduceMotion()
	});
}
/** A tap at window x (in the book or on the margins around it). */
function tap(x) {
	const zone = tapZone(x, window.innerWidth);
	if (zone === "left") view?.goLeft();
	else if (zone === "right") view?.goRight();
	post({
		type: "tap",
		zone
	});
}
/**
* ←/→, PageUp/PageDown and Space while the web view has the keyboard (after
* a click in the book): the page turns here and the app hears a tap, so it
* counts as a move. Without the focus the app's own key commands turn it.
*/
function onKey(e) {
	if (e.defaultPrevented) return;
	const turn = pageTurn(e);
	if (!turn || !view) return;
	e.preventDefault();
	if (turn === "left") view.goLeft();
	else if (turn === "right") view.goRight();
	else if (turn === "next") view.next();
	else view.prev();
	post({
		type: "tap",
		zone: turn === "left" || turn === "prev" ? "left" : "right"
	});
}
function closeView() {
	searchRun++;
	layer?.destroy();
	layer = null;
	selectedIn = null;
	try {
		view?.close();
	} catch {}
	view?.remove();
	view = null;
}
async function open(raw) {
	const run = ++opening;
	closeView();
	try {
		const req = parseOpen(raw);
		prefs = req.prefs;
		setNativeLanguage(req.lang ?? null);
		applyPrefs();
		const res = await fetch(req.url);
		if (!res.ok) throw new Error(`book: HTTP ${res.status}`);
		const file = await bookFile(req.format, await res.blob());
		if (run !== opening) return;
		const v = document.createElement("foliate-view");
		v.addEventListener("relocate", (e) => {
			const detail = e.detail;
			post(relocateMessage(detail, bookmarks, screenPage(v, detail)));
		});
		v.addEventListener("load", (e) => {
			const doc = e.detail.doc;
			doc.addEventListener("keydown", onKey);
			doc.addEventListener("click", (ev) => {
				if (ev.defaultPrevented || ev.button !== 0) return;
				if (doc.getSelection()?.toString()) return;
				const frame = doc.defaultView?.frameElement;
				const x = (frame ? frame.getBoundingClientRect().left : 0) + ev.clientX;
				setTimeout(() => {
					if (!layer?.justTapped()) tap(x);
				}, 0);
			});
			const index = e.detail.index;
			let settle;
			doc.addEventListener("selectionchange", () => {
				clearTimeout(settle);
				settle = setTimeout(() => {
					const sel = readSelection(v, doc, index);
					if (sel) {
						selectedIn = doc;
						post({
							type: "selection",
							cfi: sel.cfi,
							text: sel.text.slice(0, 1e3),
							rect: roundRect(sel.rect)
						});
					} else if (selectedIn === doc) {
						selectedIn = null;
						post({
							type: "selection",
							cfi: "",
							text: "",
							rect: {
								x: 0,
								y: 0,
								width: 0,
								height: 0
							}
						});
					}
				}, 350);
			});
		});
		layer = new HighlightLayer(v, (id, locator, rect) => post({
			type: "highlightTap",
			id,
			locator,
			rect: roundRect(rect ?? {
				x: window.innerWidth / 2,
				y: window.innerHeight / 2,
				width: 0,
				height: 0
			})
		}));
		document.body.append(v);
		view = v;
		const book = await makeBook(file);
		guardBook(book);
		if (run !== opening) return;
		await v.open(book);
		if (run !== opening) return;
		applyPrefs();
		post(tocMessage(v.book.toc));
		layer?.set(highlights);
		try {
			await v.init({ lastLocation: req.locator });
		} catch (err) {
			console.warn("saved position not found", err);
			await v.init({});
		}
	} catch (err) {
		if (run !== opening) return;
		console.error(err);
		post({
			type: "error",
			message: err instanceof Error ? err.message : String(err)
		});
	}
}
/** Searches the book; results arrive in batches, the last one with `done`. An empty query clears the highlights. */
async function search(query) {
	const v = view;
	const run = ++searchRun;
	const q = typeof query === "string" ? query.trim() : "";
	if (!v || !q) {
		v?.clearSearch();
		post(searchMessage([], true));
		return;
	}
	const hits = [];
	let sent = 0;
	try {
		for await (const r of v.search({ query: q })) {
			if (run !== searchRun) return;
			if (r === "done") break;
			if ("subitems" in r) for (const s of r.subitems) hits.push({
				cfi: s.cfi,
				excerpt: s.excerpt
			});
			else if ("cfi" in r) hits.push({
				cfi: r.cfi,
				excerpt: r.excerpt
			});
			if (hits.length - sent >= 20) {
				post(searchMessage(hits.slice(sent), false));
				sent = hits.length;
			}
			if (hits.length >= MAX_HITS) break;
		}
	} catch (err) {
		console.error(err);
	}
	if (run === searchRun) post(searchMessage(hits.slice(sent), true));
}
var ignore = (p) => void p?.catch((err) => console.warn(err));
window.vault = {
	open: (req) => void open(req),
	setPrefs: (p) => {
		prefs = normalizePrefs(p);
		applyPrefs();
	},
	next: () => ignore(view?.next()),
	prev: () => ignore(view?.prev()),
	goTo: (target) => {
		if (typeof target === "string" && target) ignore(view?.goTo(target));
	},
	search: (query) => void search(query),
	/** The scrubber: 0…1 of the book. */
	goToFraction: (f) => {
		if (typeof f === "number" && Number.isFinite(f)) ignore(view?.goToFraction(Math.min(1, Math.max(0, f))));
	},
	/** The book's highlights and notes ({locator, color, note}), drawn over the text. */
	setHighlights: (list) => {
		highlights = parseHighlights(list);
		layer?.set(highlights);
	},
	/** Drops the selection (a highlight was made of it, or its menu was dismissed). */
	clearSelection: () => {
		selectedIn?.getSelection()?.removeAllRanges();
		selectedIn = null;
	},
	/** The book's bookmarks; the app hears which are on the page on screen. */
	setBookmarks: (marks) => {
		bookmarks = parseBookmarks(marks);
		const at = view?.lastLocation;
		if (at?.cfi) post({
			type: "marks",
			marks: marksOnPage(at.cfi, bookmarks)
		});
	}
};
document.addEventListener("click", (e) => {
	if (e.button === 0) tap(e.clientX);
});
document.addEventListener("keydown", onKey);
window.matchMedia("(max-width: 699px)").addEventListener("change", applyPrefs);
applyPrefs();
post({ type: "ready" });
export { toRange as i, parse as n, toElement as r, fromElements as t };
