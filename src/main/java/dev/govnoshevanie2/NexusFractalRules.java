package dev.govnoshevanie2;

/** Bounded, allocation-free scalar fields for the versioned fractal geometry catalogue. */
public final class NexusFractalRules {
    public enum Formula {
        MANDELBROT_QUADRATIC, JULIA_QUADRATIC, BURNING_SHIP, CELTIC_MANDELBROT,
        BUFFALO_MANDELBROT, PERPENDICULAR_MANDELBROT, TRICORN, SPIDER, PHOENIX,
        MULTIBROT_CUBIC, MULTIBROT_QUARTIC, MULTIBROT_QUINTIC, MULTIBROT_SEXTIC,
        MULTIBROT_OCTIC, JULIA_CUBIC, JULIA_QUARTIC, JULIA_BURNING_SHIP,
        JULIA_CELTIC, JULIA_BUFFALO, JULIA_PERPENDICULAR, JULIA_TRICORN,
        JULIA_SPIDER, NOVA_QUADRATIC, MAGNET_TYPE_I,
        NEWTON_CUBIC, NEWTON_QUARTIC, NEWTON_QUINTIC, NEWTON_SEXTIC,
        NEWTON_OCTIC, NEWTON_SINE, NEWTON_COSINE, NEWTON_EXPONENTIAL,
        NEWTON_COSINE_SHIFT, NEWTON_RATIONAL, HALLEY_CUBIC, HALLEY_QUARTIC,
        NOVA_NEWTON, NEWTON_CUBIC_COS,
        MANDELBULB_POWER3, MANDELBULB_POWER5, MANDELBULB_POWER8,
        MANDELBULB_POWER11, MANDELBULB_TRICORN, MANDELBULB_BURNING_SHIP,
        MANDELBOX_CLASSIC, MANDELBOX_SPHERE_FOLD, MANDELBOX_TETRA_FOLD,
        MANDELBOX_OCTAHEDRAL, MANDELBOX_CROSS_FOLD, MANDELBOX_ROTATED,
        QUATERNION_JULIA, QUATERNION_MANDELBROT, QUATERNION_BURNING,
        BURNING_SHIP_3D, MENGER_ESCAPE, SIERPINSKI_ESCAPE, KLEINIAN_INVERSION,
        APOLLONIAN_INVERSION, OCTAHEDRAL_BULB, TETRAHEDRAL_BULB,
        MENGER_CUBE_SIEVE, MENGER_TETRA_SIEVE, MENGER_DIAGONAL_SIEVE,
        SIERPINSKI_TETRAHEDRON, SIERPINSKI_OCTAHEDRON, SIERPINSKI_CARPET,
        VICSEK_CROSS, VICSEK_DIAGONAL, CANTOR_DUST, CANTOR_CROSS, CANTOR_LADDER,
        KOCH_SNOWFLAKE, MOORE_CURVE, KOCH_ISLAND, SIERPINSKI_ARROWHEAD,
        DRAGON_CURVE, TWIN_DRAGON_CURVE, GOSPER_ISLAND, PEANO_CURVE,
        HILBERT_CURVE, MINKOWSKI_SAUSAGE, TETRIX_PYRAMID, TETRAHEDRAL_FOAM,
        RHOMBIC_DODECA_SIEVE,
        BARNSLEY_FERN, CLIFFORD_ATTRACTOR, DE_JONG_ATTRACTOR, IKEDA_ATTRACTOR,
        GINGERBREADMAN_MAP, HENON_ATTRACTOR, LOZI_ATTRACTOR, STANDARD_MAP,
        ARNOLD_CAT_MAP, SINE_MAP, TENT_MAP, DUFFING_MAP, CHUA_ATTRACTOR,
        LORENZ_ATTRACTOR, ROSSLER_ATTRACTOR, BEDHEAD_ATTRACTOR
    }

    public static final int FORMULA_COUNT=100;
    private static final Formula[] FORMULAS=Formula.values();
    private NexusFractalRules(){}

    /** Smoothly embeds coordinates in a bounded domain before the bounded recurrences. */
    public static double sample(int index,long seed,double x,double y,double z,double heightField,double amplitude){
        if(index<0||index>=FORMULA_COUNT)throw new IllegalArgumentException("Unknown fractal formula index "+index);
        Formula formula=FORMULAS[index];
        double u=1.65*Math.sin(x*.5),v=1.65*Math.sin(z*.5),w=1.35*Math.sin(y*.5);
        if(formula==Formula.KOCH_SNOWFLAKE||formula==Formula.MOORE_CURVE||formula==Formula.KOCH_ISLAND
                ||formula==Formula.SIERPINSKI_ARROWHEAD||formula==Formula.DRAGON_CURVE||formula==Formula.TWIN_DRAGON_CURVE
                ||formula==Formula.GOSPER_ISLAND||formula==Formula.PEANO_CURVE||formula==Formula.HILBERT_CURVE
                ||formula==Formula.MINKOWSKI_SAUSAGE){
            double curve=curveField(formula,u,v);
            return curve-Math.abs(w)*.34+amplitude*.055+verticalFold(u,v,w);
        }
        double value;
        if(index<24)value=complexEscape(formula,seed,u,v,w);
        else if(index<38)value=newtonField(formula,u,v,w);
        else if(index<60)value=threeDimensionalEscape(formula,u,v,w);
        else if(index<84)value=iteratedFold(formula,u,v,w);
        else value=attractorField(formula,seed,u,v,w);
        // A global Y gradient erased distinct fractals into identical flat layers.
        // Native world bounds and the Atlas already provide the support terrain.
        return value+amplitude*.055+verticalFold(u,v,w);
    }

    private static double verticalFold(double u,double v,double w){
        return .075*Math.sin(3.1*w+1.7*u-1.3*v);
    }

    private static double complexEscape(Formula formula,long seed,double u,double v,double w){
        double cx=u*.78,cy=v*.78,zx=0,zy=0,px=0,py=0;
        boolean julia=switch(formula){case JULIA_QUADRATIC,JULIA_CUBIC,JULIA_QUARTIC,JULIA_BURNING_SHIP,
                JULIA_CELTIC,JULIA_BUFFALO,JULIA_PERPENDICULAR,JULIA_TRICORN,JULIA_SPIDER->true;default->false;};
        if(julia){zx=u*.8;zy=v*.8;cx=-.31+.07*Math.sin(seed*.000001);cy=.58+.05*Math.cos(seed*.000001);}
        if(formula==Formula.NOVA_QUADRATIC)zx=1;
        if(formula==Formula.JULIA_BURNING_SHIP||formula==Formula.JULIA_BUFFALO){cx=-.12;cy=.34;}
        int power=switch(formula){case MULTIBROT_CUBIC,JULIA_CUBIC->3;case MULTIBROT_QUARTIC,JULIA_QUARTIC->4;
            case MULTIBROT_QUINTIC->5;case MULTIBROT_SEXTIC->6;case MULTIBROT_OCTIC->8;default->2;};
        for(int i=0;i<13;i++){
            double nx,ny;
            if(formula==Formula.BURNING_SHIP||formula==Formula.JULIA_BURNING_SHIP){
                double ax=Math.abs(zx),ay=Math.abs(zy);nx=ax*ax-ay*ay+cx;ny=2*ax*ay+cy;
            }else if(formula==Formula.CELTIC_MANDELBROT||formula==Formula.JULIA_CELTIC){
                nx=Math.abs(zx*zx-zy*zy+cx);ny=2*zx*zy+cy;
            }else if(formula==Formula.BUFFALO_MANDELBROT||formula==Formula.JULIA_BUFFALO){
                nx=Math.abs(zx*zx-zy*zy+cx);ny=Math.abs(2*zx*zy+cy);
            }else if(formula==Formula.PERPENDICULAR_MANDELBROT||formula==Formula.JULIA_PERPENDICULAR){
                nx=zx*zx-zy*zy+cx;ny=2*Math.abs(zx)*zy+cy;
            }else if(formula==Formula.TRICORN||formula==Formula.JULIA_TRICORN){
                nx=zx*zx-zy*zy+cx;ny=-2*zx*zy+cy;
            }else if(formula==Formula.SPIDER||formula==Formula.JULIA_SPIDER){
                cx+=zx;cy+=zy;nx=zx*zx-zy*zy+cx;ny=2*zx*zy+cy;
            }else if(formula==Formula.PHOENIX){
                nx=zx*zx-zy*zy+cx+.18*px;ny=2*zx*zy+cy-.22*py;
            }else if(formula==Formula.NOVA_QUADRATIC){
                double fr=zx*zx-zy*zy-1,fi=2*zx*zy,den=4*(zx*zx+zy*zy);
                if(den<1e-9)den=1e-9;
                nx=zx-(fr*2*zx+fi*2*zy)/den+cx*.7;
                ny=zy-(fi*2*zx-fr*2*zy)/den+cy*.7;
            }else if(formula==Formula.MAGNET_TYPE_I){
                double nr=zx*zx-zy*zy+cx-1,ni=2*zx*zy+cy;
                double dr=2*zx+cx-2,di=2*zy,den=dr*dr+di*di;
                if(den<1e-10)den=1e-10;
                double qr=(nr*dr+ni*di)/den,qi=(ni*dr-nr*di)/den;
                nx=qr*qr-qi*qi;ny=2*qr*qi;
            }else{
                double pr=zx,pi=zy;
                for(int p=1;p<power;p++){double tr=pr*zx-pi*zy;pi=pr*zy+pi*zx;pr=tr;}
                nx=pr+cx;ny=pi+cy;
            }
            px=zx;py=zy;zx=nx;zy=ny;
            double r2=zx*zx+zy*zy;
            if(!Double.isFinite(r2))return -.62-Math.abs(w)*.12;
            if(r2>64){
                double smooth=i+1-Math.log(Math.max(1.000001,Math.log(Math.sqrt(r2))))/Math.log(Math.max(2,power));
                double orbitDetail=formula==Formula.BUFFALO_MANDELBROT||formula==Formula.JULIA_BUFFALO
                        ?Math.sin(zx*1.7+zy*2.1)*.07
                        :formula==Formula.PERPENDICULAR_MANDELBROT||formula==Formula.JULIA_PERPENDICULAR
                        ?Math.cos(zx*.8-zy*2.5)*.09:0;
                return Math.max(-.62,Math.min(.42,smooth/13.0-.52-Math.abs(w)*.12+orbitDetail));
            }
        }
        return .43-Math.abs(w)*.2;
    }

    private static double newtonField(Formula formula,double u,double v,double w){
        double x=u*.74,y=v*.74,lastStep=1;
        int degree=switch(formula){case NEWTON_QUARTIC,HALLEY_QUARTIC->4;case NEWTON_QUINTIC->5;case NEWTON_SEXTIC->6;case NEWTON_OCTIC->8;default->3;};
        int steps=0;
        for(int i=0;i<12;i++){
            steps=i+1;
            double fr,fi,dr,di;
            if(formula==Formula.NEWTON_SINE||formula==Formula.NEWTON_CUBIC_COS){
                double sr=Math.sin(x)*Math.cosh(clamp(y,-8,8)),si=Math.cos(x)*Math.sinh(clamp(y,-8,8));
                double cr=Math.cos(x)*Math.cosh(clamp(y,-8,8)),ci=-Math.sin(x)*Math.sinh(clamp(y,-8,8));
                if(formula==Formula.NEWTON_SINE){fr=sr;fi=si;dr=cr;di=ci;}
                else {double pr=x,pi=y;for(int p=1;p<3;p++){double t=pr*x-pi*y;pi=pr*y+pi*x;pr=t;}fr=pr+cr-1;fi=pi+ci;dr=3*(x*x-y*y)-sr;di=6*x*y-si;}
            }else if(formula==Formula.NEWTON_COSINE||formula==Formula.NEWTON_COSINE_SHIFT){
                double sr=Math.sin(x)*Math.cosh(clamp(y,-8,8)),si=Math.cos(x)*Math.sinh(clamp(y,-8,8));
                double cr=Math.cos(x)*Math.cosh(clamp(y,-8,8)),ci=-Math.sin(x)*Math.sinh(clamp(y,-8,8));
                fr=cr-(formula==Formula.NEWTON_COSINE_SHIFT?1:x);fi=ci-(formula==Formula.NEWTON_COSINE_SHIFT?0:y);dr=-sr-(formula==Formula.NEWTON_COSINE_SHIFT?0:1);di=-si;
            }else if(formula==Formula.NEWTON_EXPONENTIAL){
                double er=Math.exp(clamp(x,-8,8))*Math.cos(y),ei=Math.exp(clamp(x,-8,8))*Math.sin(y);fr=er-1;fi=ei;dr=er;di=ei;
            }else{
                double pr=x,pi=y;for(int p=1;p<degree;p++){double t=pr*x-pi*y;pi=pr*y+pi*x;pr=t;}
                double rr=pr*x-pi*y,ri=pr*y+pi*x;
                if(formula==Formula.NEWTON_RATIONAL){fr=rr-x+1;fi=ri-y;dr=degree*pr-1;di=degree*pi;}
                else if(formula==Formula.NOVA_NEWTON){fr=rr-1+x*.14-y*.06;fi=ri+y*.14+x*.06;dr=degree*pr+.14;di=degree*pi+.06;}
                else {fr=rr-1;fi=ri;dr=degree*pr;di=degree*pi;}
            }
            double den=dr*dr+di*di;
            if(!Double.isFinite(den)||den<1e-8)break;
            double qx=(fr*dr+fi*di)/den,qy=(fi*dr-fr*di)/den;
            if(formula==Formula.HALLEY_CUBIC||formula==Formula.HALLEY_QUARTIC){
                double p2r=x*x-y*y,p2i=2*x*y;
                double secondR=formula==Formula.HALLEY_QUARTIC?12*p2r:6*x,secondI=formula==Formula.HALLEY_QUARTIC?12*p2i:6*y;
                double nr=2*(fr*dr-fi*di),ni=2*(fr*di+fi*dr);
                double br=2*(dr*dr-di*di)-(fr*secondR-fi*secondI),bi=4*dr*di-(fr*secondI+fi*secondR);
                double bd=br*br+bi*bi;if(bd>1e-8){qx=(nr*br+ni*bi)/bd;qy=(ni*br-nr*bi)/bd;}
            }
            lastStep=Math.hypot(qx,qy);x-=clamp(qx,-2,2);y-=clamp(qy,-2,2);
            if(formula==Formula.NOVA_NEWTON){x+=.08; y-=.035;}
            if(!Double.isFinite(x)||!Double.isFinite(y)||Math.abs(x)+Math.abs(y)>64)return -.58;
            if(lastStep<1e-5)break;
        }
        int roots=formula==Formula.NEWTON_SINE||formula==Formula.NEWTON_COSINE||formula==Formula.NEWTON_COSINE_SHIFT?2:degree;
        double angle=Math.atan2(y,x),sector=angle*roots/(Math.PI*2)+.5*roots;
        int root=Math.floorMod((int)Math.floor(sector),roots);
        double center=(root+.5)*Math.PI*2/roots-Math.PI;
        double angularError=Math.abs(Math.atan2(Math.sin(angle-center),Math.cos(angle-center)));
        double basinMargin=Math.max(0,1-angularError/(Math.PI/roots));
        double basinSign=(root&1)==0?1:-1;
        return basinSign*(.15+.28*basinMargin)+(steps/12.0-.5)*.11
                -Math.min(.3,lastStep)*.18-Math.abs(w)*.11;
    }

    private static double threeDimensionalEscape(Formula formula,double u,double v,double w){
        double x=u*.72,y=v*.72,z=w*.72,cx=x,cy=y,cz=z,previousW=.11;
        for(int i=0;i<11;i++){
            double r2=x*x+y*y+z*z;
            if(!Double.isFinite(r2))return -.65;
            if(r2>64){
                if(formula==Formula.KLEINIAN_INVERSION||formula==Formula.APOLLONIAN_INVERSION)
                    return .60-i*.075-Math.abs(w)*.20+Math.sin(r2*(formula==Formula.KLEINIAN_INVERSION?1.7:2.3))*.055;
                return i/11.0-.48-Math.abs(w)*.04;
            }
            if(formula==Formula.MANDELBULB_POWER3||formula==Formula.MANDELBULB_POWER5||formula==Formula.MANDELBULB_POWER8
                    ||formula==Formula.MANDELBULB_POWER11||formula==Formula.MANDELBULB_TRICORN||formula==Formula.MANDELBULB_BURNING_SHIP
                    ||formula==Formula.BURNING_SHIP_3D||formula==Formula.OCTAHEDRAL_BULB||formula==Formula.TETRAHEDRAL_BULB){
                int power=switch(formula){case MANDELBULB_POWER3->3;case MANDELBULB_POWER5->5;case MANDELBULB_POWER8->8;case MANDELBULB_POWER11->11;default->4;};
                if(formula==Formula.BURNING_SHIP_3D){x=Math.abs(x);y=Math.abs(y);z=Math.abs(z);}
                if(formula==Formula.OCTAHEDRAL_BULB){double t=(Math.abs(x)+Math.abs(y)+Math.abs(z))*.5;x=Math.abs(x)-t;y=Math.abs(y)-t;z=Math.abs(z)-t;}
                if(formula==Formula.TETRAHEDRAL_BULB){x=Math.abs(x);y=Math.abs(y);z=Math.abs(z);if(x+y<z){double t=z;z=x+y;x=t-y;y=t-x;}if(x+z<y){double t=y;y=x+z;x=t-z;z=t-x;}}
                double r=Math.sqrt(r2);if(r<1e-9){x=cx;y=cy;z=cz;continue;}
                double theta=Math.acos(clamp(z/r,-1,1)),phi=Math.atan2(y,x);
                if(formula==Formula.MANDELBULB_TRICORN)phi=-phi;
                if(formula==Formula.MANDELBULB_BURNING_SHIP){theta=Math.abs(theta);phi=Math.abs(phi);}
                double rp=Math.pow(r,power),st=Math.sin(theta*power),nt=theta*power;
                x=rp*st*Math.cos(phi*power)+cx;y=rp*st*Math.sin(phi*power)+cy;z=rp*Math.cos(nt)+cz;
            }else if(formula==Formula.QUATERNION_JULIA||formula==Formula.QUATERNION_MANDELBROT||formula==Formula.QUATERNION_BURNING){
                if(formula==Formula.QUATERNION_BURNING){x=Math.abs(x);y=Math.abs(y);z=Math.abs(z);}
                double qw=previousW,qx=x,qy=y,qz=z;
                double nw=qw*qw-qx*qx-qy*qy-qz*qz;
                double nx=2*qw*qx,ny=2*qw*qy,nz=2*qw*qz;
                previousW=nw+(formula==Formula.QUATERNION_JULIA?.18:0);
                x=nx+(formula==Formula.QUATERNION_MANDELBROT?cx:.23);y=ny+(formula==Formula.QUATERNION_MANDELBROT?cy:-.17);z=nz+(formula==Formula.QUATERNION_MANDELBROT?cz:.31);
            }else if(formula==Formula.MENGER_ESCAPE||formula==Formula.SIERPINSKI_ESCAPE){
                x=Math.abs(x);y=Math.abs(y);z=Math.abs(z);
                if(formula==Formula.SIERPINSKI_ESCAPE){if(x+y<z){double t=z;z=x+y;x=t-y;y=t-x;}if(x+z<y){double t=y;y=x+z;x=t-z;z=t-x;}}
                else {double hi=Math.max(x,Math.max(y,z)),lo=Math.min(x,Math.min(y,z));double mid=x+y+z-hi-lo;x=hi*2.7-1.6;y=mid*2.7-1.6;z=lo*2.7-1.6;}
                x+=cx*.35;y+=cy*.35;z+=cz*.35;
            }else if(formula==Formula.KLEINIAN_INVERSION||formula==Formula.APOLLONIAN_INVERSION){
                double q=Math.max(.12,r2);double scale=(formula==Formula.KLEINIAN_INVERSION?1.6:2.2)/q;
                x=x*scale+cx*.24;y=y*scale+cy*.24;z=z*scale+cz*.24;
            }else{
                x=boxFold(x,formula);y=boxFold(y,formula);z=boxFold(z,formula);
                double scale=formula==Formula.MANDELBOX_ROTATED?-.92:2.0;
                if(formula==Formula.MANDELBOX_TETRA_FOLD){if(x+y<0){double t=x;x=-y;y=-t;}if(x+z<0){double t=x;x=-z;z=-t;}if(y+z<0){double t=y;y=-z;z=-t;}}
                if(formula==Formula.MANDELBOX_OCTAHEDRAL){double t=(x+y+z)/3;x-=t;y-=t;z-=t;}
                if(formula==Formula.MANDELBOX_CROSS_FOLD){double t=Math.min(Math.abs(x),Math.min(Math.abs(y),Math.abs(z)));x-=Math.copySign(t,x);y-=Math.copySign(t,y);z-=Math.copySign(t,z);}
                double rr=x*x+y*y+z*z,fold=rr<.25?4:rr<1?1/rr:1;
                x=x*fold*scale+cx;y=y*fold*scale+cy;z=z*fold*scale+cz;
                if(formula==Formula.MANDELBOX_SPHERE_FOLD){x+=.12*Math.sin(y);z+=.12*Math.sin(x);}
            }
        }
        if(formula==Formula.KLEINIAN_INVERSION||formula==Formula.APOLLONIAN_INVERSION){
            double radius=Math.sqrt(x*x+y*y+z*z);
            double target=formula==Formula.KLEINIAN_INVERSION?.72:1.12;
            return .34-Math.abs(radius-target)*.42-Math.abs(w)*.2;
        }
        return .32-Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)))*.42-Math.abs(w)*.16;
    }

    private static double boxFold(double v,Formula formula){
        double limit=formula==Formula.MANDELBOX_CROSS_FOLD?.72:formula==Formula.MANDELBOX_TETRA_FOLD?1.25:1;
        return Math.abs(v)>limit?Math.copySign(2*limit-Math.abs(v),v):v;
    }

    private static double curveField(Formula formula,double u,double v){
        double x=(u+1.65)/3.3,y=(v+1.65)/3.3,distance;
        if(formula==Formula.KOCH_SNOWFLAKE||formula==Formula.KOCH_ISLAND){
            double cx=.5,cy=.2886751345948129;
            double best=Double.POSITIVE_INFINITY;
            for(int side=0;side<3;side++){
                double a=side*Math.PI*2/3,cs=Math.cos(a),sn=Math.sin(a),dx=x-cx,dy=y-cy;
                best=Math.min(best,curveLSystemDistance(Formula.KOCH_SNOWFLAKE,.5+dx*cs-dy*sn,.5+dx*sn+dy*cs));
            }
            distance=best;
            if(formula==Formula.KOCH_ISLAND){
                boolean inside=y>=Math.abs(x-.5)*Math.sqrt(3)&&y<=Math.sqrt(3)*(1-Math.max(x,1-x));
                inside=y>.15&&y<.9&&Math.abs(x-.5)<(.9-y)*.667;
                return (inside ? .24 : -.16)-Math.min(distance,1)*.08;
            }
        }else if(formula==Formula.SIERPINSKI_ARROWHEAD||formula==Formula.DRAGON_CURVE
                ||formula==Formula.GOSPER_ISLAND||formula==Formula.MINKOWSKI_SAUSAGE){
            distance=curveLSystemDistance(formula,x,y);
        }else if(formula==Formula.TWIN_DRAGON_CURVE){
            distance=twinDragonDistance(x,y);
        }else if(formula==Formula.PEANO_CURVE){
            distance=gridCurveDistance(x,y,9,false);
        }else{
            distance=gridCurveDistance(x,y,8,formula==Formula.MOORE_CURVE);
        }
        double bias=formula==Formula.MOORE_CURVE?.025:0;
        return .37+bias-Math.min(distance,1)*.2;
    }

    /** Inverse subdivision of the named L-system, choosing the child nearest its base segment. */
    private static double curveLSystemDistance(Formula formula,double x,double y){
        int state=0;double angleStep,scale;
        if(formula==Formula.KOCH_SNOWFLAKE){angleStep=Math.PI/3;scale=3;}
        else if(formula==Formula.SIERPINSKI_ARROWHEAD){angleStep=Math.PI/3;scale=2;}
        else if(formula==Formula.GOSPER_ISLAND){angleStep=Math.PI/3;scale=Math.sqrt(7);}
        else if(formula==Formula.MINKOWSKI_SAUSAGE){angleStep=Math.PI/2;scale=4;}
        else {angleStep=Math.PI/2;scale=Math.sqrt(2);}
        for(int depth=0;depth<6;depth++){
            String rule=curveRule(formula,state);int childCount=curveChildren(rule);
            double best=Double.POSITIVE_INFINITY,bx=0,by=0;int bestState=state;
            for(int child=0;child<childCount;child++){
                double heading=0,px=0,py=0;int seen=0;char symbol='F';
                for(int at=0;at<rule.length();at++){
                    char token=rule.charAt(at);
                    if(token=='+'){heading+=angleStep;continue;}
                    if(token=='-'){heading-=angleStep;continue;}
                    if(token!='F'&&token!='A'&&token!='B')continue;
                    if(seen++==child){symbol=token;break;}
                    px+=Math.cos(heading);py+=Math.sin(heading);
                }
                double tx=px/scale,ty=py/scale,dx=(x-tx)*scale,dy=(y-ty)*scale;
                double cs=Math.cos(heading),sn=Math.sin(heading),qx=dx*cs+dy*sn,qy=-dx*sn+dy*cs;
                double error=segmentDistance(qx,qy);
                if(error<best){best=error;bx=qx;by=qy;bestState=symbol=='B'?1:symbol=='A'?0:state;}
            }
            x=bx;y=by;state=bestState;
        }
        return segmentDistance(x,y);
    }
    private static String curveRule(Formula formula,int state){
        return switch(formula){
            case KOCH_SNOWFLAKE->"F+F--F+F";
            case SIERPINSKI_ARROWHEAD->state==0?"B-A-B":"A+B+A";
            case DRAGON_CURVE->state==0?"A+B+":"-A-B";
            case GOSPER_ISLAND->state==0?"A-B--B+A++AA+B-":"+A-BB--B-A++A+B";
            case MINKOWSKI_SAUSAGE->"F+F-F-FF+F+F-F";
            default->throw new IllegalArgumentException("No L-system recurrence for "+formula);
        };
    }
    private static int curveChildren(String rule){
        int count=0;for(int i=0;i<rule.length();i++){char c=rule.charAt(i);if(c=='F'||c=='A'||c=='B')count++;}return count;
    }
    private static double segmentDistance(double x,double y){
        double dx=clamp(x,0,1)-x;return Math.hypot(dx,y);
    }
    private static double twinDragonDistance(double x,double y){
        for(int depth=0;depth<6;depth++){
            double ax=x*2+2*y,ay=2*y-2*x;
            double bx=(x-1)*2+2*y,by=2*y-2*(x-1);
            double da=segmentDistance(ax,ay),db=segmentDistance(bx,by);
            if(da<=db){x=ax;y=ay;}else{x=bx;y=by;}
        }
        return segmentDistance(x,y);
    }
    /** Order-three Hilbert and Peano polylines, evaluated without storing a point array. */
    private static double gridCurveDistance(double x,double y,int side,boolean closed){
        int cells=side*side;double best=Double.POSITIVE_INFINITY,px=0,py=0;
        for(int i=0;i<cells;i++){
            int gx,gy;
            if(side==9){int row=i/9,col=i%9;gx=(row&1)==0?col:8-col;gy=row;}
            else {long xy=hilbertPoint(i,3);gx=(int)(xy>>>32);gy=(int)xy;}
            double qx=(gx+.5)/side,qy=(gy+.5)/side;
            if(i>0)best=Math.min(best,segmentDistance(x,y,px,py,qx,qy));
            px=qx;py=qy;
        }
        if(closed)best=Math.min(best,segmentDistance(x,y,px,py,.5/side,.5/side));
        return best;
    }
    private static double segmentDistance(double x,double y,double ax,double ay,double bx,double by){
        double dx=bx-ax,dy=by-ay,den=dx*dx+dy*dy;
        double t=den==0?0:clamp(((x-ax)*dx+(y-ay)*dy)/den,0,1);
        return Math.hypot(x-(ax+t*dx),y-(ay+t*dy));
    }
    private static long hilbertPoint(int distance,int order){
        int x=0,y=0,t=distance;
        for(int s=1;s<(1<<order);s*=2){
            int rx=1&(t/2),ry=1&(t^rx);
            if(ry==0){if(rx==1){x=s-1-x;y=s-1-y;}int q=x;x=y;y=q;}
            x+=s*rx;y+=s*ry;t/=4;
        }
        return (long)x<<32|(y&0xffffffffL);
    }

    private static double iteratedFold(Formula formula,double u,double v,double w){
        double x=u,y=v,z=w,scale=1;
        for(int i=0;i<7;i++){
            double ax=Math.abs(x),ay=Math.abs(y),az=Math.abs(z);
            switch(formula){
                case MENGER_CUBE_SIEVE->{x=2.8*ax-1.55;y=2.8*ay-1.55;z=2.8*az-1.55;}
                case MENGER_TETRA_SIEVE->{if(x+y<0){double t=x;x=-y;y=-t;}if(x+z<0){double t=x;x=-z;z=-t;}if(y+z<0){double t=y;y=-z;z=-t;}x=2.35*x-.9;y=2.35*y-.9;z=2.35*z-.9;}
                case MENGER_DIAGONAL_SIEVE->{double hi=Math.max(ax,Math.max(ay,az)),lo=Math.min(ax,Math.min(ay,az));x=2.7*hi-1.45;y=2.7*(ax+ay+az-hi-lo)-1.45;z=2.7*lo-1.45;}
                case SIERPINSKI_TETRAHEDRON->{if(x+y<0){double t=x;x=-y;y=-t;}if(x+z<0){double t=x;x=-z;z=-t;}if(y+z<0){double t=y;y=-z;z=-t;}x=2*x-1;y=2*y-1;z=2*z-1;}
                case SIERPINSKI_OCTAHEDRON->{double t=(ax+ay+az)*.5;x=Math.copySign(Math.abs(ax-t),x)*2;y=Math.copySign(Math.abs(ay-t),y)*2;z=Math.copySign(Math.abs(az-t),z)*2;}
                case SIERPINSKI_CARPET->{x=2.8*periodic(x,2);y=2.8*periodic(y,2);z=2.8*periodic(z,2);if(Math.abs(x)>.72&&Math.abs(z)>.72)y+=Math.copySign(.45,y==0?1:y);}
                case VICSEK_CROSS->{double m=Math.max(ax,Math.max(ay,az));if(ax+ay+az>1.45*m){x*=2.6;y*=2.6;z*=2.6;}else{x=2.6*periodic(x,1.2);y=2.6*periodic(y,1.2);z=2.6*periodic(z,1.2);}}
                case VICSEK_DIAGONAL->{double t=(x+y+z)/3;x=2.4*(x-t);y=2.4*(y-t);z=2.4*(z-t);}
                case CANTOR_DUST->{x=3*periodic(x,2);y=3*periodic(y,2);z=3*periodic(z,2);}
                case CANTOR_CROSS->{double m=Math.max(ax,Math.max(ay,az));if(ax+ay+az>1.3*m){x=2.5*periodic(x,1.6);y=2.5*periodic(y,1.6);z=2.5*periodic(z,1.6);}else{x*=2.5;y*=2.5;z*=2.5;}}
                case CANTOR_LADDER->{x=2.9*periodic(x,1.8);z=2.9*periodic(z,1.8);y=2.2*periodic(y,1.4);}
                case KOCH_SNOWFLAKE,MOORE_CURVE,KOCH_ISLAND,SIERPINSKI_ARROWHEAD,DRAGON_CURVE,TWIN_DRAGON_CURVE,GOSPER_ISLAND,PEANO_CURVE,HILBERT_CURVE,MINKOWSKI_SAUSAGE->{throw new IllegalStateException("Curve dispatch missing");}
                case TETRIX_PYRAMID->{if(x+y<0){double t=x;x=-y;y=-t;}if(x+z<0){double t=x;x=-z;z=-t;}if(y+z<0){double t=y;y=-z;z=-t;}x=2.1*x-.75;y=2.1*y-.75;z=2.1*z-.75;}
                case TETRAHEDRAL_FOAM->{double p=x+y+z,q=x+y-z,r=x-y+z,t=-x+y+z;x=2.2*periodic(p,1.6);y=2.2*periodic(q,1.6);z=2.2*periodic(r+t*.3,1.6);}
                case RHOMBIC_DODECA_SIEVE->{double sum=ax+ay+az,m=Math.max(ax,Math.max(ay,az));x=2.6*periodic(x,1.7);y=2.6*periodic(y,1.7);z=2.6*periodic(z,1.7);if(sum-m>.7){x+=Math.copySign(.35,x);y+=Math.copySign(.35,y);z+=Math.copySign(.35,z);}}
                default->throw new IllegalArgumentException("Not an IFS formula: "+formula);
            }
            scale*=1.13;
            if(!Double.isFinite(x+y+z))return -.65;
            x=periodic(x,4);y=periodic(y,4);z=periodic(z,4);
        }
        double shape=Math.max(Math.abs(x),Math.max(Math.abs(y),Math.abs(z)));
        return .34-shape*.18-Math.abs(w)*.3+Math.sin(scale*.31)*.025;
    }

    private static double attractorField(Formula formula,long seed,double u,double v,double w){
        double x=u*.7,y=v*.7,z=w*.3;
        for(int i=0;i<12;i++){
            double nx,ny,nz=z;
            switch(formula){
                case BARNSLEY_FERN->{long h=mix(seed+i*0x9e3779b97f4a7c15L+(long)(Math.abs(x+y)*10000));if((h&7)==0){nx=.16*x;ny=.16*y+1.6;}else if((h&7)<3){nx=.82*x+.04*y;ny=-.04*x+.82*y+1.6;}else{nx=.2*x-.26*y;ny=.23*x+.22*y+1.6;}}
                case CLIFFORD_ATTRACTOR->{nx=Math.sin(1.4*y)+.72*Math.cos(1.4*x);ny=Math.sin(1.7*x)-.86*Math.cos(1.7*y);}
                case DE_JONG_ATTRACTOR->{nx=Math.sin(1.3*y)-Math.cos(1.7*x);ny=Math.sin(1.9*x)-Math.cos(.8*y);}
                case IKEDA_ATTRACTOR->{double t=.4-6/(1+x*x+y*y);nx=1+.9*(x*Math.cos(t)-y*Math.sin(t));ny=.9*(x*Math.sin(t)+y*Math.cos(t));}
                case GINGERBREADMAN_MAP->{nx=1-y+Math.abs(x);ny=x;}
                case HENON_ATTRACTOR->{nx=1-1.35*x*x+y;ny=.28*x;}
                case LOZI_ATTRACTOR->{nx=1-1.7*Math.abs(x)+y;ny=.42*x;}
                case STANDARD_MAP->{ny=y+.62*Math.sin(x);nx=x+ny;}
                case ARNOLD_CAT_MAP->{nx=periodic(x+y,2.4);ny=periodic(x+2*y,2.4);}
                case SINE_MAP->{nx=2.2*Math.sin(1.4*y);ny=2.2*Math.sin(1.2*x);}
                case TENT_MAP->{nx=1.8*(1.1*Math.abs(x)-.55);ny=1.8*(1.1*Math.abs(y)-.55);}
                case DUFFING_MAP->{nx=y;ny=-.18*x-.24*y+1.1*y*y*y;}
                case CHUA_ATTRACTOR->{double f=.16*x-.5*(.9-.5)*(Math.abs(x+1)-Math.abs(x-1));nx=x+.2*(y-x-f);ny=y+.2*(x-y+z);nz=z-.2*.7*y;}
                case LORENZ_ATTRACTOR->{nx=x+.08*10*(y-x);ny=y+.08*(x*(27-z)-y);nz=z+.08*(x*y-2.66*z);}
                case ROSSLER_ATTRACTOR->{nx=x+.08*(-y-z);ny=y+.08*(x+.2*y);nz=z+.08*(.2+z*(x-5.7));}
                case BEDHEAD_ATTRACTOR->{nx=Math.sin(x*y/1.1)*y+Math.cos(.9*x-y);ny=x+Math.sin(y)/1.1;}
                default->throw new IllegalArgumentException("Not an attractor formula: "+formula);
            }
            x=clamp(nx,-4,4);y=clamp(ny,-4,4);z=clamp(nz,-4,4);
        }
        if(formula==Formula.KLEINIAN_INVERSION)return .35-Math.abs(Math.sqrt(x*x+y*y+z*z)-.72)*.75-Math.abs(w)*.22;
        if(formula==Formula.APOLLONIAN_INVERSION)return .36-Math.abs(Math.sqrt(x*x+y*y+z*z)-1.12)*.72-Math.abs(w)*.22;
        if(formula==Formula.STANDARD_MAP)return .32*Math.sin(x*1.7+y*.8)*Math.cos(y*1.2-x*.3)-Math.abs(w)*.22;
        return .54-Math.max(Math.abs(x),Math.abs(y))*.26-Math.abs(z)*.22-Math.abs(w)*.22;
    }

    private static double clamp(double x,double min,double max){return Math.max(min,Math.min(max,x));}
    private static double periodic(double x,double period){return x-period*Math.floor(x/period+.5);}
    private static long mix(long n){n=(n^(n>>>30))*0xbf58476d1ce4e5b9L;n=(n^(n>>>27))*0x94d049bb133111ebL;return n^(n>>>31);}
}
