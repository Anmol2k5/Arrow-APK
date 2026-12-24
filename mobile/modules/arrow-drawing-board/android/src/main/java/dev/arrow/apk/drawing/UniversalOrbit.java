package dev.arrow.apk.drawing;

/** Camera units are scene units; radius fits the narrower FOV in both orientations. */
public final class UniversalOrbit {
    double x,y,z,radius=1,span=1.18,yaw=.65,pitch=.26, tx,ty,tz,ts=1.18;
    boolean moving;
    public static double halfFov(double aspect) {
        return Math.atan(Math.tan(Math.toRadians(21))*Math.min(1,Math.max(.001,aspect)));
    }
    void frame(double cx,double cy,double cz,double r, boolean smooth){
        if(!(Double.isFinite(cx)&&Double.isFinite(cy)&&Double.isFinite(cz)&&Double.isFinite(r))||r<=0)return;
        radius=Math.max(.0005,r); tx=cx;ty=cy;tz=cz;ts=radius*1.18;
        moving=smooth;
        if(!moving){x=tx;y=ty;z=tz;span=ts;}
    }
    void orbit(double dx,double dy){yaw=Math.IEEEremainder(yaw-dx*.008,2*Math.PI);pitch=Math.max(-1.52,Math.min(1.52,pitch+dy*.008));}
    void pan(double dx,double dy,int w,int h){
        moving=false; double gain=2*span/Math.max(1,Math.min(w,h));
        x+=gain*(-dx*Math.cos(yaw)-dy*Math.sin(yaw)*Math.sin(pitch));y+=gain*dy*Math.cos(pitch);
        z+=gain*(dx*Math.sin(yaw)-dy*Math.cos(yaw)*Math.sin(pitch));
    }
    void zoom(double factor){if(Double.isFinite(factor)&&factor>0){moving=false;span=Math.max(radius*.025,Math.min(radius*50,span/factor));}}
    boolean advance(double dt){
        if(!moving)return false;double a=1-Math.exp(-15*Math.min(.1,Math.max(.001,dt)));
        x+=(tx-x)*a;y+=(ty-y)*a;z+=(tz-z)*a;span+=(ts-span)*a;
        if(Math.abs(x-tx)+Math.abs(y-ty)+Math.abs(z-tz)+Math.abs(span-ts)<radius*.001){moving=false;x=tx;y=ty;z=tz;span=ts;}
        return moving;
    }
    double distance(double aspect){return span/Math.sin(halfFov(aspect));}
    void eye(double aspect,double[] out){
        double d=distance(aspect),cp=Math.cos(pitch);
        out[0]=x+d*Math.sin(yaw)*cp;out[1]=y+d*Math.sin(pitch);out[2]=z+d*Math.cos(yaw)*cp;
    }
}
