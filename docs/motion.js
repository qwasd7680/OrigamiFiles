// Small motion primitives for this static site. Only unsettled springs request frames.
window.OrigamiMotion = (() => {
  const reduced = matchMedia('(prefers-reduced-motion: reduce)');
  const timings = {
    quick: [150, 'cubic-bezier(.31,.94,.34,1)'],
    fade: [200, 'cubic-bezier(.34,.8,.34,1)'],
    dissolve: [300, 'cubic-bezier(.34,.88,.34,1)'],
    fast: [350, 'cubic-bezier(.42,1.67,.21,.90)'],
    move: [500, 'cubic-bezier(.38,1.21,.22,1)'],
    slow: [650, 'cubic-bezier(.39,1.29,.35,.98)']
  };
  const animations = new Set();
  function play(node, frames, timing = 'move', delay = 0) {
    if (reduced.matches || !node?.animate) return;
    const [duration, easing] = timings[timing];
    const run = node.animate(frames, {duration, easing, delay, fill: 'backwards'});
    animations.add(run);
    run.onfinish = run.oncancel = () => animations.delete(run);
    return run;
  }
  reduced.addEventListener('change', () => {
    if (reduced.matches) for (const run of animations) run.finish();
  });

  // Exact damped oscillator step, preserving velocity when a scroll or gesture reverses.
  // One coordinate per track lets a scene retarget directly, skipping intermediate stops.
  function spring(initial, draw, stiffness = 380, damping = .8) {
    const position = initial.slice();
    const velocity = initial.map(() => 0);
    const decay = Math.sqrt(stiffness) * damping;
    const frequency = Math.sqrt(stiffness - decay ** 2);
    let target = initial.slice();
    let frame = 0;
    let last = 0;

    function snap() {
      cancelAnimationFrame(frame);
      frame = 0;
      velocity.fill(0);
      target.forEach((value, i) => { position[i] = value; });
      draw(...position);
    }

    function tick(time) {
      // Keep intermediate poses after a delayed frame, but settle immediately
      // when a previously backgrounded tab becomes visible again.
      const gap = time - last;
      const seconds = Math.max(0, gap > 1200 ? gap : Math.min(40, gap)) / 1000;
      last = time;
      const cos = Math.cos(seconds * frequency);
      const sin = Math.sin(seconds * frequency) / frequency;
      const amplitude = Math.exp(-decay * seconds);
      let moving = false;
      for (let i = 0; i < position.length; i++) {
        const offset = position[i] - target[i];
        const v = velocity[i];
        position[i] = target[i] + amplitude * (offset * cos + (v + decay * offset) * sin);
        velocity[i] = amplitude * (v * cos - (decay * v + stiffness * offset) * sin);
        if (Math.abs(position[i] - target[i]) > .00025 || Math.abs(velocity[i]) > .004) moving = true;
      }
      if (!moving) return snap();
      draw(...position);
      frame = requestAnimationFrame(tick);
    }

    reduced.addEventListener('change', snap);
    return (next, instant = false) => {
      target = next;
      if (instant || reduced.matches) return snap();
      if (!frame) {
        last = performance.now();
        frame = requestAnimationFrame(tick);
      }
    };
  }

  // The contour has the same cubic control points in every pose. Each lobe is
  // smooth at its join, even halfway between a four-leaf silhouette and a disc.
  const points = 72;
  function outline(lobes, depth, rotation = 0) {
    return Array.from({length: points}, (_, i) => {
      const angle = 2 * Math.PI * i / points;
      const radius = 49 - depth * (.5 - .5 * Math.cos(angle * lobes + rotation));
      return [50 + radius * Math.cos(angle), 50 + radius * Math.sin(angle)];
    });
  }
  function contour(path, poses, weights) {
    const p = poses[0].map((_, i) => {
      let x = 0, y = 0;
      for (let j = 0; j < poses.length; j++) {
        x += poses[j][i][0] * weights[j];
        y += poses[j][i][1] * weights[j];
      }
      return [x, y];
    });
    const pair = (x,y) => x.toFixed(2) + ' ' + y.toFixed(2);
    let d = 'M' + pair(...p[0]);
    for (let i = 0; i < points; i++) {
      const a = p[(i + points - 1) % points], b = p[i];
      const c = p[(i + 1) % points], e = p[(i + 2) % points];
      d += 'C' + pair(b[0] + (c[0] - a[0])/6, b[1] + (c[1] - a[1])/6)
        + ' ' + pair(c[0] - (e[0] - b[0])/6, c[1] - (e[1] - b[1])/6)
        + ' ' + pair(...c);
    }
    path.setAttribute('d', d + 'Z');
  }

  // Let quick repeated taps replace the last ink wave instead of accumulating elements.
  function ink(event) {
    if (reduced.matches || event.button > 0) return;
    const surface = event.target.closest('.button, .circle, .steps button, .media-file, .transport, .package, .alternate, .history-actions button');
    if (!surface || surface.disabled) return;
    const rect = surface.getBoundingClientRect();
    const x = event.clientX == null ? rect.width / 2 : event.clientX - rect.left;
    const y = event.clientY == null ? rect.height / 2 : event.clientY - rect.top;
    surface.style.setProperty('--tap-x', x + 'px');
    surface.style.setProperty('--tap-y', y + 'px');
    surface.classList.toggle('ink-a', !surface.classList.contains('ink-a'));
    surface.classList.toggle('ink-b', !surface.classList.contains('ink-a'));
  }
  document.addEventListener('pointerdown', ink, {passive:true});
  document.addEventListener('keydown', event => {
    if (!event.repeat && [' ', 'Enter'].includes(event.key)) ink(event);
  });
  return { reduced, play, spring, outline, contour };
})();
