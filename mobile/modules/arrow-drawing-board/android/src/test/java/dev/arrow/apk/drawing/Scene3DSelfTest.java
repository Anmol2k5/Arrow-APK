package dev.arrow.apk.drawing;

import java.util.Arrays;

public class Scene3DSelfTest {
    static long coverage(int[] data){
        return Arrays.stream(data).filter(pixel -> pixel!=0xff101A30).count();
    }
    public static void main(String[] args){
        Scene3D engine=new Scene3D();
        for(int i=0;i<=360;i++){
            double a=Math.toRadians(i);
            assert Math.abs(Scene3D.drivenAngle(a)-Scene3D.drivenAngle(0)+a/2)<1e-9;
            assert Scene3D.springHeight(a)>6*.19;
            double dx=Scene3D.R*Math.sin(a),dy=Scene3D.pistonHeight(a)-Scene3D.BASE-Scene3D.R*Math.cos(a);
            assert Math.abs(Math.hypot(dx,dy)-Scene3D.L)<1e-9;
        }
        for(String model:new String[]{"cube","piston","water","spring","gears"}){
            int[] frame=engine.render(model,-.54,.32,1,.9).clone();
            assert coverage(frame)>12000;
            assert coverage(engine.render(model,-.54,.32,.6,.9))<coverage(frame);
            assert !Arrays.equals(frame,engine.render(model,.32,.72,1,.9));
            assert Arrays.equals(frame,engine.render(model,-.54,.32,1,.9));
            if(!model.equals("water")&&!model.equals("cube"))assert !Arrays.equals(frame,engine.render(model,-.54,.32,1,3));
            assert coverage(engine.render(model,Double.NaN,0,1,0))==0;
            for(int i=0;i<12;i++)engine.render(model,i*.5,1.5,2.3,i*.5);
        }
        String dims=":1:0:0:0:70:90:80:0:0:15";
        for(int id=0;id<10;id++){
            String packet="parts;"+id+dims;
            int[] first=engine.render(packet,-.54,.32,1,0).clone();
            assert coverage(first)>5000 : "empty shape "+id;
            assert Arrays.equals(first,engine.render(packet,-.54,.32,1,0));
            assert !Arrays.equals(first,engine.render(packet,.22,.7,1,0));
        }
        String single="parts;0"+dims;
        for(String bad:new String[]{"parts;","parts;10"+dims,single+";unknown",single+";",
            single.replace(":70:",":0:"),single.replace(":70:",":-1:"),single.replace(":70:",":NaN:"),
            "parts"+(";1"+dims).repeat(19)}){
            assert coverage(engine.render(bad,0,0,1,0))==0;
        }
        engine.render("unknown",0,0,1,0);
        assert coverage(engine.pixels())==0;
        for(double z:new double[]{.1,.5,.2}){
            engine.raster(new Scene3D.V(-2,-2,z),new Scene3D.V(100,0,z),new Scene3D.V(0,100,z),(int)(100*z));
        }
        assert engine.pixels()[Scene3D.SIZE*20+20]==50;
        System.out.println("PASS 3D depth, clipping, projection, orbit, zoom and fixed rod length");
    }
}
