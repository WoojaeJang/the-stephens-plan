package io.github.woojaejang.stephensplan.game;

import io.github.woojaejang.stephensplan.game.ChallengeGame.Move;
import io.github.woojaejang.stephensplan.game.ChallengeGame.Point;
import java.util.*;

// Final shot uses a circular rink with radius 340. The projector interpolates 20 samples per second.
final class ChallengeField {
  private static final class Stone {
    double x, y, vx, vy;

    Stone(double angle, Move move) {
      double c = Math.cos(angle), s = Math.sin(angle);
      x = 310*c;
      y = 310*s;
      if (move != null) {
        // Phones all aim from the bottom of their own rotated view.
        vx = 2.6 * ( move.x()*s - move.y()*c);
        vy = 2.6 * (-move.x()*c - move.y()*s);
      }
    }

    void move(double wall) {
      double speed = Math.hypot(vx,vy);
      if (speed == 0) return;
      double drag = Math.max(0, 1 - 46.0/120/speed);
      vx *= drag;
      vy *= drag;
      x += vx/120;
      y += vy/120;
      double d = Math.hypot(x,y);
      if (d <= wall) return;
      double nx = x/d, ny = y/d;
      x = nx*wall;
      y = ny*wall;
      double bounce = 1.8*Math.max(0, vx*nx + vy*ny);
      vx -= bounce*nx;
      vy -= bounce*ny;
    }

    void hit(Stone b, double gap) {
      double dx = b.x-x, dy = b.y-y, squared = dx*dx + dy*dy;
      if (squared >= gap*gap) return;
      double d = Math.sqrt(squared), nx = d == 0 ? 1 : dx/d, ny = d == 0 ? 0 : dy/d;
      double shift = (gap-d)/2;
      x -= shift*nx;
      y -= shift*ny;
      b.x += shift*nx;
      b.y += shift*ny;
      double impulse = 0.95*Math.max(0, (vx-b.vx)*nx + (vy-b.vy)*ny);
      vx -= impulse*nx;
      vy -= impulse*ny;
      b.vx += impulse*nx;
      b.vy += impulse*ny;
    }
  }

  static List<int[]> slide(List<Long> players, Map<Long, Move> moves, Map<Long, Integer> scores) {
    int n = players.size();
    double r = Math.min(18, 940.0/n);
    var stones = new Stone[n];
    for (int i=0; i<n; i++)
      stones[i] = new Stone(Math.PI/2 + i*2*Math.PI/n, moves.get(players.get(i)));
    var frames = new ArrayList<int[]>();
    for (int step=0; step<=720; step++) {
      if (step%6 == 0) {
        int[] xy = new int[n*2];
        for (int i=0; i<n; i++) {
          xy[2*i] = (int)Math.round(stones[i].x*10);
          xy[2*i+1] = (int)Math.round(stones[i].y*10);
        }
        frames.add(xy);
      }
      if (step == 720) break;
      for (var p : stones) p.move(340-r);
      for (int i=0; i<n; i++)
        for (int j=i+1; j<n; j++) stones[i].hit(stones[j], 2*r);
    }
    for (int i=0; i<n; i++) if (moves.containsKey(players.get(i)))
      scores.put(players.get(i), (int)Math.round(1000*Math.hypot(stones[i].x,stones[i].y)));
    return frames;
  }

  // Clip the shared 1000 x 700 map to the nearer half-plane for every other star.
  static Map<Long, List<Point>> divide(Map<Long, Move> moves, Map<Long, Integer> scores) {
    var sites = new LinkedHashMap<Move, List<Long>>();
    moves.forEach((id,p) -> sites.computeIfAbsent(p, key -> new ArrayList<>()).add(id));
    var cells = new HashMap<Long,List<Point>>();
    for (var p : sites.keySet()) {
      List<Point> poly = List.of(new Point(0,0),new Point(1000,0),new Point(1000,700),new Point(0,700));
      for (var q : sites.keySet()) {
        if (p.equals(q)) continue;
        double dx = q.x()-p.x(), dy = q.y()-p.y();
        double mid = (dx*(q.x()+p.x()) + dy*(q.y()+p.y()))/2;
        var clipped = new ArrayList<Point>();
        var a = poly.getLast();
        double da = a.x()*dx+a.y()*dy-mid;
        for (var b : poly) {
          double db = b.x()*dx+b.y()*dy-mid;
          if ((da>0) != (db>0)) {
            double t = da/(da-db);
            clipped.add(new Point(a.x()+t*(b.x()-a.x()),a.y()+t*(b.y()-a.y())));
          }
          if (db<=0) clipped.add(b);
          a = b;
          da = db;
        }
        poly = clipped;
      }
      double twiceArea = 0;
      var prev = poly.getLast();
      for (var b : poly) {
        twiceArea += prev.x()*b.y()-prev.y()*b.x();
        prev = b;
      }
      // Identical taps share one territory. Store millionths of the whole map.
      var owners = sites.get(p);
      int share = (int)Math.round(Math.abs(twiceArea)*1_000_000/(2*700_000*owners.size()));
      for (long id : owners) {
        cells.put(id,poly);
        scores.put(id,share);
      }
    }
    return cells;
  }
}
