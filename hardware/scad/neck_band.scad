// Neck band (rear arc and two folding arms) and the boom (display arm) that carries the head.
// Folds like glasses, after the user's drawing of 2026-12-08 and the OUVER SMART "BEND" model:
//   - the rear arc holds a vertical M2 pivot at each side;
//   - a short right arm and a long left arm turn on those pivots and fold in like glasses temples;
//   - the long arm ends in a third vertical pivot (the elbow); the flat boom hangs under it,
//     swings in to the body's middle line when worn and carries the head under the chin, and
//     folds back under the left arm when closed.
// Included by the part files and the assembly; it draws nothing by itself.
//
// World coordinates (the wearer's view): +x right, +y forward, +z up, z = 0 on the band's bottom.
// The band carries no electronics: everything is in the display head.

include <params.scad>
use <lib.scad>
include <display_head.scad>

// ---- band
neck_r = neck_base_circ / (2 * PI);
band_ri = neck_r + band_clear;                        // inner radius of the band
function band_w_at(t) = band_front_w + (band_back_w - band_front_w) * (1 - sin(t)) / 2;
// t is the angle from the side: on the right (s = 1) from +x towards +y, on the left mirrored
function band_pt(t, s = 1) = let(w = band_w_at(t), r = band_ri + w / 2) [s * r * cos(t), r * sin(t), w];
// sample from t0 to t1 in steps of about s degrees, both ends included
function band_path(t0, t1, st, s = 1) = let(n = max(1, ceil(abs(t1 - t0) / st))) [for (i = [0 : n]) band_pt(t0 + (t1 - t0) * i / n, s)];
arc_pts = band_path(band_hinge_t, -180 - band_hinge_t, 6);
function xy(p) = [p[0], p[1]];
function hinge_xy(s) = xy(band_pt(band_hinge_t, s));    // side pivot axis
lap_z = band_h / 2;                                     // arm below, arc above
elbow = xy(band_pt(arm_long_t, -1));                    // elbow axis, at the left arm's end

// ---- boom (world plan): a smooth curve from the elbow, along the arm's direction, into a
// straight run along +y to the head's hinge on the middle line. It lies under the arm, so it can
// fold back beneath it. The bar stops short of the hinge axis: only the round knuckle reaches it,
// so the bar's square edges stay clear of the head as it tilts.
boom_z0 = -hinge_gap - boom_t;                          // bottom of the boom
head_k = [0, head_fwd, boom_z0 + boom_t / 2];           // head hinge axis (along x)
arm_dir = [sin(arm_long_t), cos(arm_long_t)];           // left arm's direction at its end (inwards, forwards)
boom_curve = [for (i = [0 : 16]) let(t = i / 16,
    p = bez3(elbow, elbow + boom_l1 * arm_dir, xy(head_k) - [0, boom_l2], xy(head_k) - [0, boom_w / 2 + 0.5], t))
  [p[0], p[1], t < 0.7 ? boom_w0 : boom_w0 + (boom_w - boom_w0) * (t - 0.7) / 0.3]];

// Head frame: head coordinates to world, hinged at the boom's tip and tilted by head_tilt.
module at_head() {
  translate(head_k)
    multmatrix([[-1, 0, 0, 0], [0, sin(head_tilt), cos(head_tilt), 0], [0, cos(head_tilt), -sin(head_tilt), 0], [0, 0, 0, 1]])
      translate(-head_hinge()) children();
}

// ---- bought parts (world coordinates): all in the head
module xiao_body() { at_head() xiao_body_head(); }
module button_body() { at_head() button_body_head(); }
module battery_body() { at_head() battery_body_head(); }
module oled_world() { at_head() oled_body(); }

// ---- pivots
module hinge_disc(h = band_h) { facet_post(hinge_d, h, 1.0); }
// countersunk M2 from the top of a part whose top is at z = top
module screw_from_top(top) {
  translate([0, 0, -50]) cylinder(d = m2_clear, h = 100);
  translate([0, 0, top - m2_head_h + 0.01]) cylinder(d1 = m2_clear, d2 = m2_head_d + 0.2, h = m2_head_h);
}
// hex nut trap from below (bottom at z = z0), the nut seated at its top
module nut_trap(z0, depth) {
  translate([0, 0, z0 - 0.01]) rotate([0, 0, 30]) cylinder(d = m2_nut_af / cos(30), h = depth, $fn = 6);
}

// ---- printed parts
// The rear arc: the upper half of each side pivot. Printed upside down (top face on the bed).
module band_arc() {
  difference() {
    union() {
      swept_bar(arc_pts, band_h, band_c);
      for (s = [-1, 1]) translate(hinge_xy(s)) hinge_disc();
    }
    for (s = [-1, 1]) translate(hinge_xy(s)) {
      // room for the arm's half, the whole way round, so the arm can fold
      translate([0, 0, -1]) cylinder(d = hinge_d + 2 * fit_slide, h = lap_z + hinge_gap / 2 + 1);
      screw_from_top(band_h);
    }
    // accent line along the top
    translate([0, 0, band_h]) swept_groove([for (p = arc_pts) xy(p)], 0, 1.0);
  }
}

// One arm: s = 1 is the short right arm, s = -1 the long left arm with the elbow.
module arm(s) {
  t1 = s > 0 ? arm_short_t : arm_long_t;
  pts = band_path(band_hinge_t, t1, 5, s);
  difference() {
    union() {
      swept_bar(pts, band_h, band_c);
      translate(hinge_xy(s)) hinge_disc();
      if (s < 0) translate(elbow) hinge_disc();       // the elbow's upper half
    }
    translate(hinge_xy(s)) {
      // room for the arc's half
      translate([0, 0, lap_z - hinge_gap / 2]) cylinder(d = hinge_d + 2 * fit_slide, h = band_h);
      cylinder(d = m2_clear, h = band_h);
      // the nut sits at the trap's top, so an M2 × 10 countersunk screw reaches through
      nut_trap(0, m2_nut_h + 1.0);
    }
    if (s < 0) translate(elbow) screw_from_top(band_h);
    // accent line along the top
    translate([0, 0, band_h]) swept_groove([for (p = pts) xy(p)], 0, 1.0);
  }
}

// The boom in world coordinates. Printed flat, top face up.
module boom() {
  difference() {
    union() {
      translate([0, 0, boom_z0]) {
        swept_bar(boom_curve, boom_t, 1.2);
        translate(elbow) hinge_disc(boom_t);
      }
      // the head's hinge knuckle: a round end across x, between the head's two knuckles
      translate(head_k) rotate([0, 90, 0]) cylinder(d = knuckle_d, h = boom_w, center = true);
    }
    // hinge axle along x
    translate(head_k) rotate([0, 90, 0]) cylinder(d = m2_clear, h = boom_w + 2, center = true);
    // elbow: the screw's shank and its nut, sunk deep enough that the M2 × 16 reaches through it
    translate(elbow) {
      cylinder(d = m2_clear, h = 100, center = true);
      nut_trap(boom_z0, band_h + hinge_gap + boom_t - elbow_screw_l + m2_nut_h);
    }
    // accent groove along the top, from past the elbow to before the head
    translate([0, 0, -hinge_gap]) swept_groove([for (i = [4 : 13]) xy(boom_curve[i])], 0, 0.8);
  }
}
module boom_print() { translate([0, 0, -boom_z0]) boom(); }

module head_front_world() { at_head() head_front(); }
module head_back_world() { at_head() head_back(); }

// The closed outer form holding the bought parts, for the containment check.
module envelope() { at_head() head_outer(); }
