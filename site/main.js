// Every part of the page works the way the app does. No libraries.
const $ = (what, from = document) => from.querySelector(what);
const $$ = (what, from = document) => [...from.querySelectorAll(what)];
const root = document.documentElement;
const calm = matchMedia("(prefers-reduced-motion: reduce)");
const feel = (ms = 12) => navigator.vibrate?.(ms);
const near = (element, margin, then) => {
  const seen = new IntersectionObserver(([entry]) => { if (entry.isIntersecting) { seen.disconnect(); then(); } }, { rootMargin: margin });
  seen.observe(element);
};

/* The recording at the top. It rests when nobody can see it, and whenever it is pressed. */
{
  const phone = $("[data-loop]"), video = $("video", phone);
  let wanted = !calm.matches, visible = true;
  const settle = () => {
    if (wanted && visible) video.play().catch(() => {}); else video.pause();
    phone.toggleAttribute("data-paused", !wanted);
    phone.setAttribute("aria-label", wanted ? "Pause the recording" : "Play the recording");
  };
  phone.addEventListener("click", () => { wanted = !wanted; settle(); });
  calm.addEventListener("change", () => { wanted = !calm.matches; settle(); });
  new IntersectionObserver(([entry]) => { visible = entry.isIntersecting; settle(); }).observe(phone);
}

/* Logging a set: tap the tick, or push the row to the right. */
{
  const sets = $$(".set"), box = $(".sets"), finished = $(".finished"), total = $("[data-sets]"), today = $(".days .today");
  const before = 27;
  let finishing;
  const kg = set => +$(".load b", set).textContent;
  const done = set => set.classList.contains("done");

  const tally = () => {
    const now = sets.filter(done).length;
    total.textContent = before + now;
    today.style.setProperty("--sets", now);
    $("b", today).textContent = now || "";
    clearTimeout(finishing);
    if (now === sets.length) finishing = setTimeout(finish, 620);
  };
  const log = (set, on, by) => {
    set.dataset.by = by;
    if (by === "tap") set.offsetWidth; // the green starts from the tick, not from the edge
    set.classList.toggle("done", on);
    const tick = $(".tick", set);
    tick.setAttribute("aria-pressed", on);
    $$(".step", set).forEach(step => { step.disabled = on; });
    if (on) feel();
    tally();
  };
  const finish = () => {
    const lifted = sets.reduce((sum, set) => sum + kg(set) * set.dataset.reps, 0);
    $("[data-lifted]").textContent = lifted.toLocaleString("en-IN");
    const follow = box.contains(document.activeElement);
    finished.hidden = false;
    box.classList.add("over");
    feel([14, 60, 24]);
    if (follow) $("[data-again]").focus({ preventScroll: true });
  };
  $("[data-again]").addEventListener("click", () => {
    finished.hidden = true;
    box.classList.remove("over");
    sets.forEach(set => { $(".load b", set).textContent = set.dataset.kg; log(set, false, "swipe"); });
    $(".tick", sets[0]).focus({ preventScroll: true });
  });

  for (const set of sets) {
    const row = $(".row", set), fill = $(".fill", set);
    let drag, dragged = false;
    $$(".step", set).forEach(step => step.addEventListener("click", () => {
      const next = Math.min(200, Math.max(20, kg(set) + +step.dataset.by));
      $(".load b", set).textContent = next;
    }));
    $(".tick", set).addEventListener("click", () => log(set, !done(set), "tap"));
    set.addEventListener("click", event => { if (dragged) { event.preventDefault(); event.stopPropagation(); dragged = false; } }, true);

    set.addEventListener("pointerdown", event => {
      if (drag || !event.isPrimary || event.button) return;
      dragged = false;
      drag = { id: event.pointerId, x: event.clientX, y: event.clientY, at: 0, path: [[event.timeStamp, event.clientX]], on: false };
    });
    set.addEventListener("pointermove", event => {
      if (event.pointerId !== drag?.id) return;
      const dx = event.clientX - drag.x, dy = event.clientY - drag.y;
      if (!drag.on) {
        if (Math.abs(dy) > 10 && Math.abs(dy) > Math.abs(dx)) { drag = null; return; }
        if (Math.abs(dx) < 8) return;
        drag.on = true; drag.x += Math.sign(dx) * 8;
        set.setPointerCapture(event.pointerId);
        set.classList.add("dragging");
      }
      drag.path.push([event.timeStamp, event.clientX]);
      const way = done(set) ? -1 : 1, move = (event.clientX - drag.x) * way, width = set.offsetWidth;
      // The other way there is nothing to do, and the row says so by holding back.
      drag.at = move > 0 ? move : -(-move * width * .3) / (width + .3 * 6 * -move) * .5;
      set.style.setProperty("--x", `${drag.at * way}px`);
      fill.style.clipPath = way > 0 ? `inset(0 calc(100% - ${Math.max(0, drag.at)}px) 0 0)` : `inset(0 ${Math.max(0, drag.at)}px 0 0)`;
    });
    const drop = (event, keep) => {
      if (event.pointerId !== drag?.id) return;
      const { on, at, path } = drag;
      drag = null;
      if (!on) return;
      dragged = true;
      setTimeout(() => { dragged = false; }, 0);
      const way = done(set) ? -1 : 1;
      const from = path.findLast(([time]) => event.timeStamp - time > 60) ?? path[0];
      const speed = (event.clientX - from[1]) * way / Math.max(1, event.timeStamp - from[0]);
      row.offsetWidth;
      set.classList.remove("dragging");
      set.style.removeProperty("--x");
      if (keep && at > 0 && (at > set.offsetWidth * .3 || (speed > .35 && at > 24))) log(set, !done(set), "swipe");
      fill.style.removeProperty("clip-path");
    };
    set.addEventListener("pointerup", event => drop(event, true));
    set.addEventListener("pointercancel", event => drop(event, false));
  }
}

/* A meal: what is in it, what it comes to, and how much of it each food is. */
{
  const dishes = $$(".dish"), total = $("[data-total]"), band = $(".band"), parts = $$("i", band);
  const show = () => {
    const amounts = dishes.map(({ dataset }) => dataset.kcal * dataset.count), sum = amounts.reduce((a, b) => a + b, 0);
    dishes.forEach((dish, which) => {
      const { one, many, most } = dish.dataset, count = +dish.dataset.count, [less, more] = $$(".step", dish);
      $(".much", dish).textContent = count ? `${count} ${count === 1 ? one : many}` : "";
      $(".kcal", dish).textContent = count ? Math.round(amounts[which]) : "";
      if (document.activeElement === less && !count) more.focus();
      if (document.activeElement === more && count === +most) less.focus();
      less.hidden = !count;
      more.hidden = count === +most;
    });
    let start = 0;
    parts.forEach((part, which) => {
      part.style.transform = `translateX(${start}%)`;
      const share = sum ? (amounts[which] ?? 0) / sum * 100 : 0;
      part.classList.toggle("tight", share / 100 * band.offsetWidth < 64);
      start += share;
    });
    total.textContent = Math.round(sum).toLocaleString("en-IN");
  };
  dishes.forEach(dish => $$(".step", dish).forEach(step => step.addEventListener("click", () => {
    dish.dataset.count = Math.min(dish.dataset.most, Math.max(0, +dish.dataset.count + +step.dataset.by));
    if (step.dataset.by > 0) feel();
    show();
  })));
  new ResizeObserver(show).observe(band);
}

/* Any name for it. The same names the app knows, looked up here on the page. */
{
  const input = $("#find"), list = $(".found"), status = $("[data-found]"), tries = $$("[data-try]");
  const plain = text => text.normalize("NFKD").replace(/[\u0300-\u036f]/g, "").toLowerCase().trim();
  let things = [], telling;

  const score = (names, words) => {
    let best = 0, by = 0;
    names.forEach((name, index) => {
      const own = index ? 0 : 4;
      let points = 0;
      if (name === words) points = 90;
      else if (name.startsWith(words)) points = (/[\s,/(]/.test(name[words.length]) ? 80 : 62);
      else if (name.includes(" " + words)) points = 50;
      else if (words.includes(" ") && words.split(/\s+/).every(word => name.split(/[\s,/()-]+/).some(part => part.startsWith(word)))) points = 44;
      else if (words.length > 3 && name.includes(words)) points = 20;
      if (points && points + own > best) { best = points + own; by = index; }
    });
    return [best, by];
  };
  const line = (what, worth, under, unit) => {
    const item = document.createElement("li");
    for (const [tag, start, end] of [["span", what, worth], ["small", under, unit]]) {
      const row = document.createElement("div");
      for (const text of [start, end]) { const part = document.createElement(tag); part.textContent = text; part.dir = "auto"; row.append(part); }
      item.append(row);
    }
    return item;
  };
  const look = () => {
    const words = plain(input.value);
    tries.forEach(button => button.setAttribute("aria-pressed", button.dataset.try === input.value));
    if (!things.length) return;
    const found = !words ? [] : things.map(thing => { const [points, by] = score(thing.names, words); return { thing, by, points: points && points + thing.known }; })
      .filter(hit => hit.points).sort((a, b) => b.points - a.points || a.thing.what.length - b.thing.what.length);
    const lines = found.slice(0, 5).map(({ thing, by }) => line(thing.what, thing.worth, by ? thing.shown[by] : thing.also, thing.unit));
    if (words && !lines.length) {
      const none = document.createElement("li");
      none.className = "none"; none.textContent = "Not one it knows yet. In the app you can add it.";
      lines.push(none);
    }
    list.replaceChildren(...lines);
    clearTimeout(telling);
    telling = setTimeout(() => { status.textContent = words ? `${found.length} found` : ""; }, 700);
  };
  input.addEventListener("input", look);
  tries.forEach(button => button.addEventListener("click", () => { input.value = button.dataset.try; look(); }));

  near(input, "1500px", async () => {
    const { foods, exercises } = await (await fetch("names.json")).json();
    things = [
      ...foods.map(([what, kcal, unit, grams, known, guess, names]) => {
        const shown = [what, ...names.split("|").filter(Boolean)];
        return { what, shown, names: shown.map(plain), also: shown[1] ?? "", known: known / 12, worth: `${guess ? "~" : ""}${kcal} kcal`, unit: `1 ${unit}${/\d/.test(unit) ? "" : `, ${grams} g`}` };
      }),
      ...exercises.map(([what, muscle, names, known]) => {
        const shown = [what, ...names.split("|").filter(Boolean)];
        return { what, shown, names: shown.map(plain), also: shown[1] ?? "", known: known * 5, worth: "", unit: muscle };
      }),
    ];
    look();
  });
}

/* A goal: pull the line to a weight. The sum is the app's own, from CalorieGoal.kt. */
{
  const WEIGHT = 72.3, NEED = 2380, LOW = 57, HIGH = 94, SLOPE = 1.35;
  const handle = $(".handle"), path = $(".slope path"), slope = $(".slope");
  const tens = kcal => Math.round(kcal / 10) * 10;
  const holds = target => target > WEIGHT - 1 && target < WEIGHT + 1;
  const height = target => 45 - (target - WEIGHT) * SLOPE;
  let target = 76, drawn = 76, frame, grab;

  const draw = weight => {
    drawn = weight;
    const y = height(weight);
    path.setAttribute("d", `M0,450L880,${y * 10}L1000,${y * 10}V1000H0Z`);
    handle.style.top = `${y}%`;
  };
  const glide = to => {
    cancelAnimationFrame(frame);
    if (calm.matches) return draw(to);
    let last;
    const step = time => {
      const gap = to - drawn;
      if (Math.abs(gap) < .01) return draw(to);
      draw(drawn + gap * (1 - Math.exp(-(last ? time - last : 16) / 45)));
      last = time;
      frame = requestAnimationFrame(step);
    };
    frame = requestAnimationFrame(step);
  };
  const say = () => {
    const still = holds(target), pace = target > WEIGHT ? .25 : .5;
    const kcal = NEED + (still ? 0 : tens(pace * 1100) * Math.sign(target - WEIGHT));
    const name = still ? `${WEIGHT} kg` : `${target} kg`;
    let title = `Stay at ${name}`, when = "The same weight, week after week.";
    if (!still) {
      const day = new Date(), today = new Date();
      day.setDate(day.getDate() + Math.ceil(Math.abs(WEIGHT - target) / pace * 7 - 1e-6));
      const far = (day - today) / 864e5 > 335, date = options => day.toLocaleDateString("en-GB", options);
      title = `${name} in ${far ? `${date({ month: "short" })} ${day.getFullYear()}` : date({ month: "long" })}`;
      when = `About ${date({ day: "numeric", month: "long" })}${far ? ` ${day.getFullYear()}` : ""}, at ${pace} kg a week.`;
    }
    $("[data-goal]").textContent = title;
    $("[data-when]").textContent = when;
    $("[data-target]").textContent = name;
    $("[data-day]").textContent = kcal.toLocaleString("en-IN");
    handle.setAttribute("aria-valuenow", still ? WEIGHT : target);
    handle.setAttribute("aria-valuetext", title);
  };
  const aim = (to, quiet) => {
    const next = Math.min(HIGH, Math.max(LOW, Math.round(to)));
    if (next === target) return;
    target = next;
    if (!quiet) feel(5);
    say();
  };

  handle.addEventListener("pointerdown", event => {
    if (grab || !event.isPrimary || event.button) return;
    cancelAnimationFrame(frame);
    handle.setPointerCapture(event.pointerId);
    grab = { id: event.pointerId, y: event.clientY, from: drawn };
  });
  handle.addEventListener("pointermove", event => {
    if (event.pointerId !== grab?.id) return;
    let to = grab.from - (event.clientY - grab.y) / slope.offsetHeight * 100 / SLOPE;
    aim(to);
    const over = to > HIGH ? to - HIGH : to < LOW ? to - LOW : 0;
    if (over) to = (over > 0 ? HIGH : LOW) + over * 3 / (3 + Math.abs(over)) * .55;
    draw(to);
  });
  const release = event => { if (event.pointerId === grab?.id) { grab = null; glide(holds(target) ? WEIGHT : target); } };
  handle.addEventListener("pointerup", release);
  handle.addEventListener("pointercancel", release);
  handle.addEventListener("keydown", event => {
    const by = { ArrowUp: 1, ArrowRight: 1, ArrowDown: -1, ArrowLeft: -1, PageUp: 5, PageDown: -5 }[event.key];
    const to = event.key === "Home" ? LOW : event.key === "End" ? HIGH : by && (holds(target) && Math.abs(by) === 1 ? (by > 0 ? 74 : 71) : target + by);
    if (to == null) return;
    event.preventDefault();
    aim(to, true);
    draw(holds(target) ? WEIGHT : target);
  });
  draw(target);
  say();
}

/* The video. */
{
  const film = $(".film"), video = $("video", film);
  const play = () => { film.classList.add("playing"); video.controls = true; video.play().catch(() => film.classList.remove("playing")); };
  $("[data-play]").addEventListener("click", () => { play(); video.focus({ preventScroll: true }); });
  $("[data-watch]").addEventListener("click", play);
  video.addEventListener("ended", () => { film.classList.remove("playing"); video.controls = false; video.load(); });
}
