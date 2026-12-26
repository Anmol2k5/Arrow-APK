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
    /** Numbers only: never a screen, source recipe, account, or asset handle. */
    double[] bookmark(){ return new double[]{x,y,z,radius,span,yaw,pitch}; }
    boolean restore(double[] v){
        if(v==null||v.length!=7)return false;
        for(double c:v)if(!Double.isFinite(c))return false;
        if(Math.abs(v[0])>1e7||Math.abs(v[1])>1e7||Math.abs(v[2])>1e7||
            v[3]<.0005||v[3]>1e6||v[4]<v[3]*.025||v[4]>v[3]*50||
            Math.abs(v[5])>Math.PI||Math.abs(v[6])>1.52)return false;
        x=tx=v[0];y=ty=v[1];z=tz=v[2];radius=v[3];span=ts=v[4];yaw=v[5];pitch=v[6];
        moving=false;return true;
    }
    void orbit(double dx,double dy){yaw=Math.IEEEremainder(yaw-dx*.008,2*Math.PI);pitch=Math.max(-1.52,Math.min(1.52,pitch+dy*.008));}
    void pan(double dx,double dy,int w,int h){
        moving=false; double gain=2*span/Math.max(1,Math.min(w,h));
        x+=gain*(-dx*Math.cos(yaw)-dy*Math.sin(yaw)*Math.sin(pitch));y+=gain*dy*Math.cos(pitch);
        z+=gain*(dx*Math.sin(yaw)-dy*Math.cos(yaw)*Math.sin(pitch));
    }
    void zoom(double factor){if(Double.isFinite(factor)&&factor>0){moving=false;span=Math.max(radius*.025,Math.min(radius*50,span/factor));}}
    /** Apply one bounded camera-only request relative to the last *visible*
     * pose. Never treat user strings as coordinates, commands or expressions. */
    boolean moveFromPresented(double[] visible,String action){
        if(action==null)return false;
        switch(action){
            case "left":case "right":case "up":case "down":case "in":case "out":case "front":case "side":case "above":break;
            default:return false;
        }
        if(!restore(visible))return false;
        switch(action){
            case "left":yaw=Math.IEEEremainder(yaw-Math.PI/8,2*Math.PI);break;
            case "right":yaw=Math.IEEEremainder(yaw+Math.PI/8,2*Math.PI);break;
            case "up":pitch=Math.min(1.52,pitch+Math.PI/12);break;
            case "down":pitch=Math.max(-1.52,pitch-Math.PI/12);break;
            case "in":zoom(1.3);break;
            case "out":zoom(1/1.3);break;
            case "front":yaw=0;pitch=0;break;
            case "side":yaw=Math.PI/2;pitch=0;break;
            case "above":yaw=0;pitch=1.52;break; // avoid the look-at singularity
            default:throw new AssertionError("invalid camera operation");
        }
        return true;
    }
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
