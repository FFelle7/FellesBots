package carpetf.bot;

import static java.lang.Math.*;

/** A hollow, woven horn swept along a hooked spine. Coordinates are local to the cache deck. */
final class HarvestHorn {
    enum Finish { WALNUT, AMBER, REED, LIGHT_REED, COPPER, VERDIGRIS, GOLD }
    interface Voxel { void set(int x,int y,int z,Finish material); }

    private record Ring(double x,double y,double z,double nx,double ny,double width,double height) {
        static Ring at(double t){
            // The handle turns back over itself before descending into the broad bell.
            double u=1-t;
            double x=-14*u*u*u-3*28*u*u*t-3*19*u*t*t+11*t*t*t;
            double y=15*u*u*u+3*23*u*u*t+3*2*u*t*t+9.6*t*t*t;
            double z=-7*u*u-2*u*t;
            double dx=-14*u*u+18*u*t+30*t*t, dy=8*u*u-42*u*t+7.6*t*t;
            double norm=hypot(dx,dy);
            return new Ring(x,y,z,-dy/norm,dx/norm,.42+10.4*pow(t,1.65),.46+9.3*t*t);
        }
        void put(Voxel out,double a,double radial,double axial,Finish finish){
            double vertical=(height+radial)*sin(a);
            int px=(int)round(x+nx*vertical+ny*axial);
            int py=(int)round(y+ny*vertical-nx*axial);
            int pz=(int)round(z+(width+radial)*cos(a));
            // The hollow opens into the deck. Two opposed arched cuts give side access to the cache.
            if(py<=3 || (abs(px)<=3 && py<=8-abs(px)*.55)
                || (abs(pz)<=2 && py<=6 && px>=-12)) return;
            out.set(px,py,pz,finish);
        }
    }

    static void build(Voxel out){
        for(int i=0;i<=240;i++){
            double t=i/240.;
            Ring ring=Ring.at(t);
            int around=max(24,(int)ceil(2*PI*(ring.width+1)*3));
            for(int j=0;j<around;j++){
                double a=2*PI*j/around;
                // Diagonal reeds cross in opposite directions. Alternate which reed passes on top.
                double warp=t*7.2+a*7/(2*PI), weft=t*7.2-a*7/(2*PI);
                boolean rising=abs(warp-rint(warp))<.14, falling=abs(weft-rint(weft))<.14;
                boolean binding=abs(t-.49)<.016 || abs(t-.72)<.014 || t>.963;
                Finish base=sin(a)<-.25?Finish.WALNUT:Finish.AMBER;
                Finish finish=binding?(cos(2*a+.8)<-.45?Finish.VERDIGRIS:Finish.COPPER)
                    :rising && (!falling || (((int)round(warp+weft))&1)==0)?Finish.LIGHT_REED
                    :falling?Finish.REED:base;
                ring.put(out,a,0,0,finish);
                if(rising || binding) ring.put(out,a,.38,0,finish);
            }
        }
        Ring lip=Ring.at(1);
        for(int i=0;i<420;i++){
            double a=2*PI*i/420;
            for(int strand=0;strand<2;strand++){
                double phase=8*a+strand*PI;
                for(int j=0;j<12;j++){
                    double b=2*PI*j/12;
                    lip.put(out,a,.48+.56*cos(phase)+.55*cos(b),.48+.65*sin(phase)+.55*sin(b),
                        strand==0?Finish.GOLD:Finish.COPPER);
                }
            }
        }
    }
}

