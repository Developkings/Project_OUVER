// Display head: the whole neck-worn display in one body at the tip of the boom (user, 2026-12-08:
// no electronics in the band, so no wires run along it). Layers from the face back:
//   face wall, OLED (glass and PCB), LiPo, XIAO (parts towards the back, so the Sense microphone
//   hears through the back cover), back cover. The button sits beside the XIAO, pressed from the back.
// Included by the part files and the assembly; it draws nothing by itself.
//
// Head coordinates: x across the display, y up the display (text top at +y), z into the head from
// the face (z = 0) to the back (z = head_d). Seen from the face, +x is on the viewer's left.
// The hinge knuckles sit on the bottom edge (-y), where the boom meets the head.
//
// Fastening: two countersunk M2 screws from the face pass through the face standoffs and the
// OLED's upper holes into posts on the back cover, so one pair of screws holds the display and
// the cover. At the bottom edge two hooks on the cover's lip catch a groove in the front shell.
// The LiPo is held to the OLED's back with foam tape; the XIAO sits with its USB-C shell in the
// side wall and is held to a pad on the back cover with foam tape (hardware/README.md).

include <params.scad>
use <lib.scad>

bat = display_battery;                                    // [thickness, width, length]

// ---- layers (z)
h_pcb_z = wall + oled_glass_t;                            // OLED PCB front face
h_pcb_back = h_pcb_z + oled_pcb_t;
h_bat_z = h_pcb_back + 0.3;                               // 0.3: foam tape on the PCB's back
h_xiao_z = h_bat_z + bat[0] + fit + xiao_bot;             // XIAO PCB underside
h_zs = h_xiao_z + xiao_t + xiao_top + fit;                // split: the back cover's inner face
head_d = h_zs + wall;

// ---- outline (x, y)
h_in_r = head_r - wall;                                   // inner corner radius
h_corner = 0.3 * h_in_r;                                  // room so the square PCB clears the round corners
// the battery lies across, below the posts at the OLED's upper holes; its leads at the +x end
h_bat_y1 = oled_hole_dy / 2 - head_standoff_d / 2 - fit;
h_in_w = max(oled_pcb_w + 2 * fit + 2 * h_corner, bat[2] + bat_lead_room + 2 * fit + 2 * h_corner);
h_in_h = max(oled_pcb_h + 2 * fit + 2 * h_corner, 2 * (bat[1] - h_bat_y1 + fit + h_corner));
head_w = h_in_w + 2 * wall;
head_h = h_in_h + 2 * wall;
h_bat_x0 = -h_in_w / 2 + fit + h_corner;

// ---- XIAO and button (the XIAO's USB-C shell ends 0.5 inside the +x wall's outer face)
h_xiao_x1 = h_in_w / 2 + wall - 0.5;
h_xiao_bx1 = h_xiao_x1 - xiao_usb_over;                   // the board's USB end
h_xiao_y = 0;
h_btn_x = -h_in_w / 2 + 9;
h_btn_y = -4;
h_btn_z = head_d - 0.6 - btn_total_h;                    // plunger top 0.6 under the cover's back

// ---- cover lip and hooks
h_lip_w = 1.2;
h_lip_d = 2.0;
h_hook = [8, 0.6, 0.7];                                   // width, reach into the groove, height
h_hook_x = 10;

// ---- hinge on the bottom edge
h_knuckle_y = -head_h / 2 - knuckle_d / 2 - 0.3;
h_knuckle_z = head_d / 2;
h_knuckle_x = boom_w / 2 + fit_slide + knuckle_w / 2;    // each head knuckle beside the boom's

function head_hinge() = [0, h_knuckle_y, h_knuckle_z];

// ---- bought parts as keep-out volumes (head coordinates)
module oled_body() {
  translate([0, oled_glass_dy, wall]) box_c([oled_glass_w, oled_glass_h, oled_glass_t]);
  translate([0, 0, h_pcb_z]) difference() {
    box_c([oled_pcb_w, oled_pcb_h, oled_pcb_t]);
    for (sx = [-1, 1], sy = [-1, 1]) translate([sx * oled_hole_dx / 2, sy * oled_hole_dy / 2, -1])
      cylinder(d = oled_hole_d, h = oled_pcb_t + 2);
  }
  // soldered wire ends behind the pin row (pins along the top edge)
  translate([0, oled_pcb_h / 2 - oled_pin_edge, h_pcb_back]) box_c([oled_pin_span, 3, oled_pin_room - 0.3]);
}
module battery_body_head() {
  translate([h_bat_x0 + bat[2] / 2, h_bat_y1 - bat[1] / 2, h_bat_z]) box_c([bat[2], bat[1], bat[0]]);
  // leads and protection board tabs at the +x end
  translate([h_bat_x0 + bat[2] + (bat_lead_room - 1.5) / 2, h_bat_y1 - bat[1] / 2, h_bat_z]) box_c([bat_lead_room - 1.5, 8, bat[0] - 1]);
}
module xiao_body_head() {
  translate([h_xiao_bx1 - xiao_l / 2, h_xiao_y, h_xiao_z]) box_c([xiao_l, xiao_w, xiao_t]);
  translate([h_xiao_bx1 - xiao_l / 2, h_xiao_y, h_xiao_z - xiao_bot]) box_c([xiao_l - 2, xiao_w - 2, xiao_bot]);
  translate([h_xiao_bx1 - xiao_l / 2 - 0.5, h_xiao_y, h_xiao_z + xiao_t]) box_c([xiao_l - 2, xiao_w - 1, 2.0]);
  translate([h_xiao_x1 - xiao_usb_l / 2, h_xiao_y, h_xiao_z + xiao_t]) box_c([xiao_usb_l, xiao_usb_w, xiao_top]);
}
module button_body_head() {
  translate([h_btn_x, h_btn_y, h_btn_z]) {
    box_c([btn_body, btn_body, btn_body_h]);
    cylinder(d = btn_act_d, h = btn_total_h);
    translate([0, 0, -1.2]) box_c([btn_leg_span + 1, btn_body, 1.2]);
  }
}

module head_outer() { soft_pebble(head_w, head_h, head_d, head_r, head_cf, head_cb); }

// USB-C cable opening in the +x wall; it crosses the split, so both shells are cut.
module head_usb_cut() {
  translate([h_in_w / 2 - 0.5, h_xiao_y, h_xiao_z + xiao_t + xiao_top / 2]) rotate([0, 90, 0])
    rbox_c([usb_plug_h, usb_plug_w, wall * 3], 2.5);
}

module head_knuckle(sx) {
  // A block from the face plane (the bed when printed) up to the round knuckle, joined to the
  // front shell's bottom wall.
  translate([sx * h_knuckle_x, 0, 0]) hull() {
    translate([0, h_knuckle_y, h_knuckle_z]) rotate([0, 90, 0]) cylinder(d = knuckle_d, h = knuckle_w, center = true);
    translate([-knuckle_w / 2, h_knuckle_y - knuckle_d / 2, 0]) cube([knuckle_w, knuckle_d, 0.01]);
    translate([-knuckle_w / 2, -head_h / 2, 0]) cube([knuckle_w, wall, h_zs]);
  }
}

module head_front() {
  difference() {
    union() {
      intersection() {
        head_outer();
        translate([0, 0, -1]) box_c([head_w + 2, head_h + 2, h_zs + 1]);
      }
      head_knuckle(-1);
      head_knuckle(1);
    }
    translate([0, 0, wall]) rbox_c([h_in_w, h_in_h, head_d], h_in_r);
    // window with the raked visor bevel
    translate([0, oled_view_dy, 0]) raked_window(oled_view_w + 1.0, oled_view_h + 1.0, wall, 1.0);
    // accent line under the window
    translate([0, oled_view_dy - oled_view_h / 2 - wall - 3.2, -0.01]) box_c([head_w * 0.5, 0.8, 0.5]);
    head_usb_cut();
    // grooves for the cover's hooks in the bottom wall
    for (sx = [-1, 1]) translate([sx * h_hook_x, -h_in_h / 2 - (h_hook[1] + fit_slide) / 2 + 0.01, h_zs - h_lip_d - fit_slide])
      box_c([h_hook[0] + 2 * fit_slide, h_hook[1] + fit_slide + 0.02, h_hook[2] + 2 * fit_slide]);
    // hinge axle, and the nut trap in one knuckle's outer face
    translate([0, h_knuckle_y, h_knuckle_z]) teardrop_x(m2_clear, head_w + 2);
    translate([-h_knuckle_x - knuckle_w / 2 - 0.01, h_knuckle_y, h_knuckle_z]) rotate([0, 90, 0])
      rotate([0, 0, 30]) cylinder(d = m2_nut_af / cos(30), h = m2_nut_h, $fn = 6);
    // the face screws: countersunk from the face, through the upper standoffs
    for (sx = [-1, 1]) translate([sx * oled_hole_dx / 2, oled_hole_dy / 2, -0.01]) {
      cylinder(d = m2_clear, h = h_pcb_z + 1);
      cylinder(d1 = m2_head_d + 0.2, d2 = m2_clear, h = m2_head_h);
    }
  }
  // standoffs under the PCB's four holes; locating pins in the lower two
  for (sx = [-1, 1], sy = [-1, 1]) translate([sx * oled_hole_dx / 2, sy * oled_hole_dy / 2, wall - 0.01])
    difference() {
      cylinder(d = head_standoff_d, h = oled_glass_t + 0.01);
      if (sy > 0) translate([0, 0, -1]) cylinder(d = m2_clear, h = oled_glass_t + 2);
    }
  for (sx = [-1, 1]) translate([sx * oled_hole_dx / 2, -oled_hole_dy / 2, h_pcb_z])
    cylinder(d = oled_hole_d - 0.4, h = oled_pcb_t);
}

module head_back() {
  difference() {
    union() {
      intersection() {
        head_outer();
        translate([0, 0, h_zs]) box_c([head_w + 2, head_h + 2, head_d]);
      }
      // locating lip into the front shell, joined to the cover above the split
      difference() {
        union() {
          translate([0, 0, h_zs - h_lip_d]) rbox_c([h_in_w - 2 * fit_slide, h_in_h - 2 * fit_slide, h_lip_d + 0.01], h_in_r - fit_slide);
          translate([0, 0, h_zs]) rbox_c([h_in_w + 0.02, h_in_h + 0.02, 0.8], h_in_r);
        }
        translate([0, 0, h_zs - h_lip_d - 1]) rbox_c([h_in_w - 2 * fit_slide - 2 * h_lip_w, h_in_h - 2 * fit_slide - 2 * h_lip_w, h_lip_d + 1], max(0.5, h_in_r - fit_slide - h_lip_w));
        // the lip stops short of the XIAO's USB-C end
        translate([h_in_w / 2, h_xiao_y, h_zs - h_lip_d - 1]) box_c([6, usb_plug_w + 1, h_lip_d + 1]);
      }
      // hooks on the bottom edge of the lip
      for (sx = [-1, 1]) translate([sx * h_hook_x, -h_in_h / 2 + fit_slide - h_hook[1] / 2 + 0.01, h_zs - h_lip_d])
        box_c([h_hook[0], h_hook[1] + 0.02, h_hook[2]]);
      // posts pressing the PCB at the upper holes, with pilots for the face screws
      for (sx = [-1, 1]) translate([sx * oled_hole_dx / 2, oled_hole_dy / 2, h_pcb_back])
        difference() {
          cylinder(d = head_standoff_d, h = h_zs - h_pcb_back + 0.01);
          translate([0, 0, -0.01]) cylinder(d = m2_pilot, h = 9);
        }
      // pad for the foam tape that holds the XIAO (on its shield, clear of the USB-C shell)
      translate([h_xiao_bx1 - 13, h_xiao_y, h_xiao_z + xiao_t + 2.0 + 1.0]) box_c([8, 8, h_zs - (h_xiao_z + xiao_t + 3.0) + 0.01]);
      // pocket round the button body
      translate([h_btn_x, h_btn_y, h_btn_z + 1]) difference() {
        box_c([btn_body + 2 * fit + 2.4, btn_body + 2 * fit + 2.4, h_zs - h_btn_z - 1 + 0.01]);
        translate([0, 0, -0.01]) box_c([btn_body + 2 * fit, btn_body + 2 * fit, head_d]);
      }
    }
    head_usb_cut();
    // button: a recessed hole, so the 3 s hold cannot happen by accident
    translate([h_btn_x, h_btn_y, h_zs - 1]) cylinder(d = btn_act_d + 2 * fit + 0.4, h = wall + 2);
    translate([h_btn_x, h_btn_y, head_d - 0.6]) cylinder(d = btn_act_d + 4, h = 1);
    // microphone grille over the Sense microphone (top port assumed: check in H1)
    for (i = [-1, 0, 1]) translate([h_xiao_bx1 - xiao_l + mic_from_far + i * 1.6, h_xiao_y, h_zs - 1]) rbox_c([0.8, 12, wall + 2], 0.4);
    // accent grooves on the back
    for (sy = [-1, 1]) translate([0, sy * head_h * 0.3, head_d - 0.5]) box_c([head_w * 0.35, 0.8, 1]);
  }
}
