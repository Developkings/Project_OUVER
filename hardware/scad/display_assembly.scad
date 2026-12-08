// The worn display assembly, for the overlap check and the renders.
//   op = "all"        every body in place (preview)
//   op = "intersect"  the overlap of bodies a and b (empty when they do not overlap)
//   op = "outside"    the part of body a outside the closed housing (empty when it fits inside)
include <neck_band.scad>

op = "all";
a = "";
b = "";

module body(name) {
  if (name == "arc") band_arc();
  else if (name == "arm_right") arm(1);
  else if (name == "arm_left") arm(-1);
  else if (name == "boom") boom();
  else if (name == "head_front") head_front_world();
  else if (name == "head_back") head_back_world();
  else if (name == "xiao") xiao_body();
  else if (name == "button") button_body();
  else if (name == "battery") battery_body();
  else if (name == "oled") oled_world();
  else assert(false, str("unknown body ", name));
}

bodies = ["arc", "arm_right", "arm_left", "boom", "head_front", "head_back", "xiao", "button", "battery", "oled"];

if (op == "all") for (n = bodies) body(n);
else if (op == "intersect") intersection() { body(a); body(b); }
else if (op == "outside") difference() { body(a); envelope(); }
