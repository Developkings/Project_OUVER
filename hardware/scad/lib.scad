// Shared shape helpers for the Ouver printed parts. No parameters live here: they are in params.scad.
// The design language (user, 2026-12-08: futuristic, modern, attractive) is built from three
// shapes: the chamfered "pebble" body, the raked window bevel and the faceted swept band.
// All of them print without supports: every chamfer is 45° or steeper.

// A box with rounded vertical edges centred on the origin in x and y, from z = 0 to size[2].
module rbox_c(size, r) {
  rr = max(0.01, min(r, size[0] / 2 - 0.01, size[1] / 2 - 0.01));
  hull() for (x = [-size[0] / 2 + rr, size[0] / 2 - rr], y = [-size[1] / 2 + rr, size[1] / 2 - rr])
    translate([x, y, 0]) cylinder(r = rr, h = size[2]);
}

// A plain box centred in x and y, from z = 0 to size[2]. Used for cut-outs and keep-out volumes.
module box_c(size) {
  translate([-size[0] / 2, -size[1] / 2, 0]) cube(size);
}

// The pebble: a rounded box of w × h × d whose front (z = 0) and back (z = d) edges are cut by
// 45° chamfers cf and cb. It is the outer form of every housing.
module pebble(w, h, d, r, cf, cb) {
  e = 0.01;
  hull() {
    rbox_c([w - 2 * cf, h - 2 * cf, e], r - cf);
    translate([0, 0, cf]) rbox_c([w, h, d - cf - cb], r);
    translate([0, 0, d - e]) rbox_c([w - 2 * cb, h - 2 * cb, e], r - cb);
  }
}

// The soft pebble: the same box with rounded front and back edges (radii rf and rb) for the
// organic look (user, 2026-12-08). Each round starts at 45° and meets the face with a short 45°
// chamfer, so the part still prints face down or back down with no overhang past 45°.
module soft_pebble(w, h, d, r, rf, rb, n = 4) {
  e = 0.01;
  function ins(rr, a) = rr * (1 - sin(a));
  function zz(rr, a) = rr * (1 - cos(a));
  hull() {
    rbox_c([w - 2 * (ins(rf, 45) + zz(rf, 45)), h - 2 * (ins(rf, 45) + zz(rf, 45)), e], max(0.5, r - 0.6 * rf));
    translate([0, 0, d - e]) rbox_c([w - 2 * (ins(rb, 45) + zz(rb, 45)), h - 2 * (ins(rb, 45) + zz(rb, 45)), e], max(0.5, r - 0.6 * rb));
    for (i = [0 : n]) let(a = 45 + 45 * i / n) {
      translate([0, 0, zz(rf, a)]) rbox_c([w - 2 * ins(rf, a), h - 2 * ins(rf, a), e], max(0.5, r - ins(rf, a)));
      translate([0, 0, d - e - zz(rb, a)]) rbox_c([w - 2 * ins(rb, a), h - 2 * ins(rb, a), e], max(0.5, r - ins(rb, a)));
    }
  }
}

// A point on a cubic Bézier curve, for the boom's smooth S-curve.
function bez3(p0, p1, p2, p3, t) = pow(1 - t, 3) * p0 + 3 * pow(1 - t, 2) * t * p1 + 3 * (1 - t) * t * t * p2 + pow(t, 3) * p3;

// The same pebble shrunk by t on every side: the cavity of a shell of wall t.
module pebble_inner(w, h, d, r, cf, cb, t) {
  translate([0, 0, t]) pebble(w - 2 * t, h - 2 * t, d - 2 * t, max(0.5, r - t), max(0, cf - t * 0.41), max(0, cb - t * 0.41));
}

// A window with a 45° raked bevel: the opening is w × h at depth z = t and grows by t on each side
// towards z = 0, so the face reads as a visor. Extends a little beyond both faces for clean cuts.
module raked_window(w, h, t, r) {
  e = 0.01;
  hull() {
    translate([0, 0, -e]) rbox_c([w + 2 * t, h + 2 * t, e], r + t);
    translate([0, 0, t]) rbox_c([w, h, e], r);
  }
  translate([0, 0, t]) rbox_c([w, h, 2], r);
}

// One faceted cross-section of a swept bar: width w (horizontal), height h, with 45° chamfers c on
// the top and bottom edges. Placed at the origin; the bar is built by hulling neighbours.
module facet_post(w, h, c) {
  e = 0.01;
  hull() {
    cylinder(d = max(0.2, w - 2 * c), h = h);
    translate([0, 0, c]) cylinder(d = w, h = max(e, h - 2 * c));
  }
}

// A bar swept along a list of points [[x, y, w], ...] in the x-y plane, height h, chamfer c.
// The width can change along the path, so the band tapers.
module swept_bar(pts, h, c) {
  for (i = [0 : len(pts) - 2]) hull() {
    translate([pts[i][0], pts[i][1], 0]) facet_post(pts[i][2], h, c);
    translate([pts[i + 1][0], pts[i + 1][1], 0]) facet_post(pts[i + 1][2], h, c);
  }
}

// A groove of width g and depth g along the same points, offset outwards by off (for accent lines).
module swept_groove(pts, z, g) {
  for (i = [0 : len(pts) - 2]) hull() {
    translate([pts[i][0], pts[i][1], z - g / 2]) cylinder(d = g, h = g);
    translate([pts[i + 1][0], pts[i + 1][1], z - g / 2]) cylinder(d = g, h = g);
  }
}

// A horizontal hole along x with a teardrop top, so it prints without support when its axis lies
// flat on the bed. Centred on the origin, length l, diameter d.
module teardrop_x(d, l) {
  rotate([0, 90, 0]) translate([0, 0, -l / 2]) linear_extrude(l) hull() {
    circle(d = d);
    translate([-d / 2 * 1.414, 0]) square(0.01, center = true); // 2D -x becomes world +z

  }
}

// A hollow screw boss: outer diameter od, pilot hole d, height h, from z = 0.
module boss(od, d, h) {
  difference() {
    cylinder(d = od, h = h);
    translate([0, 0, -0.01]) cylinder(d = d, h = h + 0.02);
  }
}

// Quadratic Bezier point between p0, p1, p2 at t.
function bez2(p0, p1, p2, t) = (1 - t) * (1 - t) * p0 + 2 * (1 - t) * t * p1 + t * t * p2;
