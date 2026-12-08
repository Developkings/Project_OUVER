// The display holder folded, for renders and fold clash checks (not a printed part).
//   fr  right arm's fold angle, degrees (0 = worn, 90 = folded in)
//   fl  left arm's fold angle
//   fb  boom's swing at the elbow (0 = worn, about 154 = back under the left arm)
//   ft  head's turn at its hinge, added to the worn tilt
//   op  "all" draws everything in colour; "clash" draws the overlap of the moving groups
//       (right arm; left arm with boom and head; arc), empty when the fold is clear.
include <neck_band.scad>

fr = 0; fl = 0; fb = 0; ft = 0;
op = "all";

module turn_about(p, a) { translate(p) rotate([0, 0, a]) translate(-p) children(); }
module right_group() { turn_about(hinge_xy(1), fr) arm(1); }
module boom_group() {
  turn_about(elbow, fb) {
    boom();
    translate(head_k) rotate([ft, 0, 0]) translate(-head_k) { head_front_world(); head_back_world(); }
  }
}
module left_group() { turn_about(hinge_xy(-1), -fl) { arm(-1); boom_group(); } }

dark = [0.16, 0.17, 0.2];
if (op == "all") {
  color(dark) band_arc();
  color([0.22, 0.23, 0.27]) right_group();
  turn_about(hinge_xy(-1), -fl) {
    color([0.22, 0.23, 0.27]) arm(-1);
    turn_about(elbow, fb) {
      color(dark) boom();
      translate(head_k) rotate([ft, 0, 0]) translate(-head_k) {
        color([0.85, 0.87, 0.9]) head_front_world();
        color(dark) head_back_world();
        color([0.1, 0.8, 0.9]) oled_world();
      }
    }
  }
} else if (op == "clash") {
  intersection() { right_group(); union() { band_arc(); left_group(); } }
  intersection() { band_arc(); left_group(); }
  // the boom group against its own arm (only the elbow's discs meet, and they are apart by the gap)
  intersection() { turn_about(hinge_xy(-1), -fl) arm(-1); turn_about(hinge_xy(-1), -fl) boom_group(); }
}
