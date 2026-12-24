package dev.arrow.apk.drawing;

import android.os.Handler;
import android.view.Surface;
import com.google.android.filament.*;
import com.google.android.filament.gltfio.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** All Engine accesses happen on the Android UI thread that created it. */
final class UniversalFilament implements AutoCloseable {
    private Engine engine;private Renderer renderer;private com.google.android.filament.View view;
    private Scene scene; private Camera camera; private IndirectLight ambient;
    private int eye,light;private SwapChain swap; private UbershaderProvider materials;
    private AssetLoader loader;private ResourceLoader resources;private FilamentAsset asset;
    private Animator clip;
    private float duration;
    private double previousTime=Double.NaN;
    private boolean skin;
    private int[] instances=new int[0]; private int width,height;
    private final double[] eyePosition=new double[3];
    private final Handler handler=new Handler(android.os.Looper.getMainLooper());
    void create(Surface surface,int quality){
        Filament.init(); Gltfio.init();
        engine=Engine.create();renderer=engine.createRenderer();view=engine.createView();scene=engine.createScene();
        eye=engine.getEntityManager().create();camera=engine.createCamera(eye);
        view.setScene(scene);view.setCamera(camera);camera.setExposure(16,1f/125,100);
        view.setAntiAliasing(com.google.android.filament.View.AntiAliasing.FXAA);
        com.google.android.filament.View.DynamicResolutionOptions dr=new com.google.android.filament.View.DynamicResolutionOptions();
        dr.enabled=true;dr.minScale=quality==0?.55f:.72f;dr.maxScale=1;dr.homogeneousScaling=true;view.setDynamicResolutionOptions(dr);
        com.google.android.filament.View.AmbientOcclusionOptions ao=new com.google.android.filament.View.AmbientOcclusionOptions();
        ao.enabled=quality>0;view.setAmbientOcclusionOptions(ao);view.setShadowingEnabled(quality>0);
        // FXAA remains available on all tiers; avoid an expensive multisample buffer
        // on constrained devices. Effective MSAA count is driver-dependent.
        com.google.android.filament.View.MultiSampleAntiAliasingOptions msaa=new com.google.android.filament.View.MultiSampleAntiAliasingOptions();
        msaa.enabled=quality>=2;msaa.sampleCount=quality>=2?2:1;view.setMultiSampleAntiAliasingOptions(msaa);
        LightManager.ShadowOptions shadows=new LightManager.ShadowOptions();shadows.mapSize=quality>=2?1024:512;
        light=engine.getEntityManager().create();
        new LightManager.Builder(LightManager.Type.DIRECTIONAL).color(1,.94f,.85f).intensity(92000)
            .direction(-.55f,-.78f,-.42f).shadowOptions(shadows).castShadows(quality>0).build(engine,light);scene.addEntity(light);
        ambient=new IndirectLight.Builder().irradiance(1,new float[]{.58f,.68f,.90f}).intensity(23000).build(engine);
        scene.setIndirectLight(ambient);
        Renderer.ClearOptions clear=new Renderer.ClearOptions();clear.clear=true;clear.clearColor=new double[]{.014,.021,.037,1};renderer.setClearOptions(clear);
        materials=new UbershaderProvider(engine);loader=new AssetLoader(engine,materials,engine.getEntityManager());
        resources=new ResourceLoader(engine);swap=engine.createSwapChain(surface);
    }
    void resize(int w,int h){width=Math.max(w,1);height=Math.max(h,1);view.setViewport(new Viewport(0,0,width,height));}
    void load(UniversalPrepared data){
        ByteBuffer buffer=ByteBuffer.allocateDirect(data.glb.length).order(ByteOrder.nativeOrder());
        buffer.put(data.glb).flip();
        FilamentAsset next=loader.createAsset(buffer);
        if(next==null)throw new IllegalArgumentException("Invalid GLB");
        int[] nextInstances=new int[data.nodes.length];
        Animator nextClip=null;float nextDuration=0;boolean nextSkin=false;
        try{
            if(next.getResourceUris().length!=0)throw new IllegalArgumentException("Embedded GLB required");
            resources.loadResources(next);
            TransformManager tm=engine.getTransformManager();
            for(int i=0;i<data.nodes.length;i++){
                int e=next.getFirstEntityByName(data.nodes[i].id);
                if(e!=0)nextInstances[i]=tm.getInstance(e);
            }
            if(data.imported){
                Box box=next.getBoundingBox();float[] c=box.getCenter(),h=box.getHalfExtent();
                double r=Math.hypot(Math.hypot(h[0],h[1]),h[2]);
                if(!Double.isFinite(r)||r<=0||r>1e6||!Float.isFinite(c[0]+c[1]+c[2]))throw new IllegalArgumentException("asset bounds");
                System.arraycopy(c,0,data.center,0,3);data.radius=(float)r;data.measuredImportBounds=true;
                // Obtain animator before releasing the original glTF source. Only an already
                // locally validated embedded asset can arrive here; stage never resolves URIs.
                FilamentInstance instance=next.getInstance();
                Animator a=instance.getAnimator();
                if(a!=null && a.getAnimationCount()>0) {
                    float length=a.getAnimationDuration(0);
                    if(Float.isFinite(length)&&length>0&&length<=86400) {nextClip=a;nextDuration=length;}
                }
                nextSkin=instance.getSkinCount()>0;
                if(nextClip!=null)nextClip.applyAnimation(0,0);
                if(nextSkin&&a!=null)a.updateBoneMatrices();
            }
            next.releaseSourceData();
        }catch(RuntimeException error){loader.destroyAsset(next);throw error;}
        if(asset!=null){scene.removeEntities(asset.getEntities());loader.destroyAsset(asset);}
        engine.setAutomaticInstancingEnabled(data.mayInstance);
        asset=next;instances=nextInstances;clip=nextClip;duration=nextDuration;skin=nextSkin;
        previousTime=Double.NaN;scene.addEntities(asset.getEntities());
    }
    boolean hasImportedClip(){return clip!=null;}
    boolean frame(long nanos, UniversalPrepared model, UniversalOrbit orbit, boolean ortho,double time){
        double aspect=(double)width/Math.max(height,1),r=model.radius,d=orbit.distance(aspect);
        // World scale is arbitrary; move the near plane in when examining interiors.
        double near=Math.max(.00005,Math.min(d*.035,r*.025));
        double far=Math.max(near*10,d+Math.hypot(Math.hypot(orbit.x-model.center[0],orbit.y-model.center[1]),orbit.z-model.center[2])+r*5);
        if(ortho){double h=orbit.span/Math.min(1,aspect);camera.setProjection(Camera.Projection.ORTHO,-h*aspect,h*aspect,-h,h,near,far);}
        else camera.setProjection(42,aspect,near,far,Camera.Fov.VERTICAL);
        orbit.eye(aspect,eyePosition);camera.lookAt(eyePosition[0],eyePosition[1],eyePosition[2],orbit.x,orbit.y,orbit.z,0,1,0);
        if(clip!=null && previousTime!=time){
            clip.applyAnimation(0,(float)(time%duration));if(skin)clip.updateBoneMatrices();
        }
        if(asset!=null&&model.hasAnimation&&previousTime!=time&&instances.length==model.nodes.length){
            TransformManager tm=engine.getTransformManager();
            tm.openLocalTransformTransaction();
            for(int i=0;i<instances.length;i++)if(instances[i]!=0&&model.nodes[i].animated)
                tm.setTransform(instances[i],model.nodes[i].local);
            tm.commitLocalTransformTransaction();
        }
        previousTime=time;
        if(!renderer.beginFrame(swap,nanos))return false;
        try{renderer.setPresentationTime(nanos);renderer.render(view);}finally{renderer.endFrame();}
        return true;
    }
    interface Hit{void accept(String id);}
    void pick(float x,float y,Hit hit){
        if(asset==null)return;FilamentAsset expected=asset;
        view.pick(Math.max(0,Math.min(width-1,(int)x)),Math.max(0,Math.min(height-1,height-1-(int)y)),handler,p->{
            if(asset!=expected||p.renderable==0)return;
            String name=asset.getName(p.renderable);
            if(name!=null&&name.startsWith("#mesh:"))hit.accept(name.substring(6));
        });
    }
    public void close(){
        if(engine==null)return;clip=null;duration=0;skin=false;
        if(asset!=null){scene.removeEntities(asset.getEntities());loader.destroyAsset(asset);asset=null;}
        if(resources!=null){resources.destroy();resources=null;}
        if(loader!=null){loader.destroy();loader=null;}
        if(materials!=null){materials.destroyMaterials();materials.destroy();materials=null;}
        if(view!=null){engine.destroyView(view);view=null;}
        if(renderer!=null){engine.destroyRenderer(renderer);renderer=null;}
        if(scene!=null){engine.destroyScene(scene);scene=null;}
        if(ambient!=null){engine.destroyIndirectLight(ambient);ambient=null;}
        if(light!=0){engine.destroyEntity(light);engine.getEntityManager().destroy(light);light=0;}
        if(eye!=0){engine.destroyCameraComponent(eye);engine.getEntityManager().destroy(eye);eye=0;}
        if(swap!=null){engine.destroySwapChain(swap);engine.flushAndWait();swap=null;}
        engine.destroy();engine=null;
    }
}
