package dev.govnoshevanie2;

import java.util.ArrayList;
import java.util.List;

/** Pure horizontal pattern geometry, shared by simulation and integration checks. */
final class CrimsonPatterns {
    record Point(double x, double z) {
        Point add(Point other) { return new Point(x + other.x, z + other.z); }
        double distance(Point other) { return Math.hypot(x - other.x, z - other.z); }
    }
    record Segment(Point from, Point to) {}
    static final int[] ARC_OFFSETS = {-8, -5, -2, 1, 4, 6, 8, 10};
    static final int TENTACLE_COUNT = 5, TENTACLE_LAUNCH_INTERVAL = 15, TENTACLE_CIRCLES = 8;
    static final double TENTACLE_STEP = 3;
    static final List<Point> STAR = star();
    private CrimsonPatterns() {}

    static Point polar(double angle, double radius) {
        return new Point(Math.cos(angle) * radius, Math.sin(angle) * radius);
    }

    private static List<Point> star() {
        var points = new ArrayList<Point>(11);
        for (int i = 0; i < 10; i++) points.add(polar(-Math.PI / 2 + i * Math.PI / 5,
                (i & 1) == 0 ? 10 : 10 * .3819660112501051));
        points.add(new Point(0, 0));
        return List.copyOf(points);
    }

    /** Interpolating quadratic through start, middle and target; continue past target along its tangent. */
    static List<Point> tentacle(Point start, Point middle, Point target) {
        double cx=2*middle.x-(start.x+target.x)*.5,cz=2*middle.z-(start.z+target.z)*.5;
        final int samples=128;
        double[] xs=new double[samples+1],zs=new double[samples+1],lengths=new double[samples+1];
        xs[0]=start.x;zs[0]=start.z;
        for(int i=1;i<=samples;i++){
            double t=i/(double)samples,u=1-t;
            xs[i]=u*u*start.x+2*u*t*cx+t*t*target.x;
            zs[i]=u*u*start.z+2*u*t*cz+t*t*target.z;
            lengths[i]=lengths[i-1]+Math.hypot(xs[i]-xs[i-1],zs[i]-zs[i-1]);
        }
        double total=lengths[samples],dx=target.x-cx,dz=target.z-cz,norm=Math.hypot(dx,dz);
        if(norm<1e-9){dx=target.x-start.x;dz=target.z-start.z;norm=Math.hypot(dx,dz);}
        if(norm<1e-9){dx=1;dz=0;norm=1;}
        var result=new ArrayList<Point>(TENTACLE_CIRCLES);
        int at=1;
        for(int i=0;i<TENTACLE_CIRCLES;i++){
            double distance=i*TENTACLE_STEP;
            if(distance>=total){double extra=distance-total;result.add(new Point(target.x+dx/norm*extra,target.z+dz/norm*extra));}
            else{
                while(at<samples&&lengths[at]<distance)at++;
                double span=lengths[at]-lengths[at-1],t=span<1e-12?0:(distance-lengths[at-1])/span;
                result.add(new Point(xs[at-1]+(xs[at]-xs[at-1])*t,zs[at-1]+(zs[at]-zs[at-1])*t));
            }
        }
        return result;
    }

    static List<Point> arc(Point skeleton, Point player, double offset) {
        double signedRadius = skeleton.distance(player) - offset;
        double radius = Math.max(.05, Math.abs(signedRadius));
        double angle = Math.atan2(player.z - skeleton.z, player.x - skeleton.x)
                + (signedRadius < 0 ? Math.PI : 0);
        double step = Math.min(2 * Math.asin(Math.min(1, 2.5 / (2 * radius))), 2 * Math.PI / 7);
        var result = new ArrayList<Point>(7);
        for (int i = -3; i <= 3; i++) result.add(skeleton.add(polar(angle + i * step, radius)));
        return result;
    }

    static double triangleRadius(int triangle) { return triangle < 10 ? 10 - triangle : triangle - 9; }

    static List<Point> triangle(Point center, double angle, int triangle) {
        double rotation = angle + Math.toRadians(triangle * 10), radius = triangleRadius(triangle);
        return List.of(center.add(polar(rotation, radius)), center.add(polar(rotation + Math.PI * 2 / 3, radius)),
                center.add(polar(rotation + Math.PI * 4 / 3, radius)));
    }

    static List<Segment> consecutive(List<Point> points) {
        var result = new ArrayList<Segment>(Math.max(0, points.size() - 1));
        for (int i = 1; i < points.size(); i++) result.add(new Segment(points.get(i - 1), points.get(i)));
        return List.copyOf(result);
    }

    static List<Segment> between(List<Point> previous, List<Point> current) {
        var result = new ArrayList<Segment>(previous.size() * current.size());
        for (var from : previous) for (var to : current) result.add(new Segment(from, to));
        return List.copyOf(result);
    }

    static List<Segment> complete(List<Point> points) {
        var result = new ArrayList<Segment>(points.size() * (points.size() - 1) / 2);
        for (int i = 0; i < points.size(); i++)
            for (int j = i + 1; j < points.size(); j++) result.add(new Segment(points.get(i), points.get(j)));
        return List.copyOf(result);
    }

    static List<Segment> pentagram(Point center, double radius) {
        var vertices = new ArrayList<Point>(5);
        for (int i = 0; i < 5; i++) vertices.add(center.add(polar(-Math.PI / 2 + i * Math.PI * 2 / 5, radius)));
        var result = new ArrayList<Segment>(5);
        for (int i = 0; i < 5; i++) result.add(new Segment(vertices.get(i), vertices.get((i + 2) % 5)));
        return List.copyOf(result);
    }

    static boolean intersects(double centerX, double y, double centerZ, double radius,
                              double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        if (maxY < y || minY > y + 6) return false;
        double dx = Math.max(minX - centerX, Math.max(0, centerX - maxX));
        double dz = Math.max(minZ - centerZ, Math.max(0, centerZ - maxZ));
        return dx * dx + dz * dz <= radius * radius;
    }
}
