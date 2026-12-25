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
    // Fixed diagnostic enums only: never expose a model, URI, driver exception text
    // or screen content. A failing stage survives until the surface records it.
    private String stage="NOT_CREATED";
    String diagnosticStage(){return stage;}
    private final double[] eyePosition=new double[3];
    private final Handler handler=new Handler(android.os.Looper.getMainLooper());
    void create(Surface surface,int quality){
        stage="LIBRARY_INIT";Filament.init(); Gltfio.init();
        stage="ENGINE_CREATE";engine=Engine.create();
        stage="RENDER_OBJECTS";renderer=engine.createRenderer();view=engine.createView();scene=engine.createScene();
        stage="CAMERA_CREATE";eye=engine.getEntityManager().create();camera=engine.createCamera(eye);
        view.setScene(scene);view.setCamera(camera);camera.setExposure(16,1f/125,100);
        stage="VIEW_OPTIONS";view.setAntiAliasing(com.google.android.filament.View.AntiAliasing.FXAA);
        com.google.android.filament.View.DynamicResolutionOptions dr=new com.google.android.filament.View.DynamicResolutionOptions();
        dr.enabled=true;dr.minScale=quality==0?.55f:.72f;dr.maxScale=1;dr.homogeneousScaling=true;view.setDynamicResolutionOptions(dr);
        com.google.android.filament.View.AmbientOcclusionOptions ao=new com.google.android.filament.View.AmbientOcclusionOptions();
        ao.enabled=quality>0;view.setAmbientOcclusionOptions(ao);view.setShadowingEnabled(quality>0);
        // FXAA remains available on all tiers; avoid an expensive multisample buffer
        // on constrained devices. Effective MSAA count is driver-dependent.
        com.google.android.filament.View.MultiSampleAntiAliasingOptions msaa=new com.google.android.filament.View.MultiSampleAntiAliasingOptions();
        msaa.enabled=quality>=2;msaa.sampleCount=quality>=2?2:1;view.setMultiSampleAntiAliasingOptions(msaa);
        stage="LIGHTING";LightManager.ShadowOptions shadows=new LightManager.ShadowOptions();shadows.mapSize=quality>=2?1024:512;
        light=engine.getEntityManager().create();
        new LightManager.Builder(LightManager.Type.DIRECTIONAL).color(1,.94f,.85f).intensity(92000)
            .direction(-.55f,-.78f,-.42f).shadowOptions(shadows).castShadows(quality>0).build(engine,light);scene.addEntity(light);
        ambient=new IndirectLight.Builder().irradiance(1,new float[]{.58f,.68f,.90f}).intensity(23000).build(engine);
        scene.setIndirectLight(ambient);
        Renderer.ClearOptions clear=new Renderer.ClearOptions();clear.clear=true;clear.clearColor=new double[]{.014,.021,.037,1};renderer.setClearOptions(clear);
        stage="MATERIAL_PROVIDER";materials=new UbershaderProvider(engine);loader=new AssetLoader(engine,materials,engine.getEntityManager());
        stage="RESOURCE_LOADER";resources=new ResourceLoader(engine);
        stage="SWAP_CHAIN";swap=engine.createSwapChain(surface);stage="CREATED";
    }
    void resize(int w,int h){stage="RESIZE";width=Math.max(w,1);height=Math.max(h,1);view.setViewport(new Viewport(0,0,width,height));stage="RESIZED";}
    /**
     * TextureView resize changes the native buffer geometry. A viewport update
     * alone cannot resize the EGLSurface / Vulkan swapchain reliably.
     * Filament v1.75.0 UiHelper.TextureViewHandler explicitly requires recreating
     * the swapchain on onSurfaceTextureSizeChanged, and ModelViewer drains prior
     * frames before that rebuild. Keep the scene, asset, and animation intact.
     */
    void resizeSurface(Surface surface,int w,int h){
        if(w<1||h<1||surface==null||!surface.isValid())throw new IllegalArgumentException("Invalid resized surface");
        stage="RESIZE_DRAIN";
        if(!engine.flushAndWait(1_500_000_000L))throw new IllegalStateException("Resize drain timed out");
        if(swap!=null){
            stage="RESIZE_DESTROY_SWAP_CHAIN";
            SwapChain old=swap;swap=null;engine.destroySwapChain(old);
            stage="RESIZE_RELEASE_SWAP_CHAIN";
            if(!engine.flushAndWait(1_500_000_000L))throw new IllegalStateException("Swapchain release timed out");
        }
        stage="RESIZE_CREATE_SWAP_CHAIN";swap=engine.createSwapChain(surface);
        resize(w,h);
    }
    void load(UniversalPrepared data){
        stage="ASSET_BUFFER";ByteBuffer buffer=ByteBuffer.allocateDirect(data.glb.length).order(ByteOrder.nativeOrder());
        buffer.put(data.glb).flip();
        stage="ASSET_CREATE";FilamentAsset next=loader.createAsset(buffer);
        if(next==null)throw new IllegalArgumentException("Invalid GLB");
        // AssetLoader.destroy does not destroy assets or their entities.
        // Retain the new asset until the entire scene install succeeds; failed
        // post-load replacement must never strand an unowned native asset.
        boolean replacing=false,installed=false;
        try{
            int[] nextInstances=new int[data.nodes.length];
            Animator nextClip=null;float nextDuration=0;boolean nextSkin=false;
            stage="ASSET_URIS";if(next.getResourceUris().length!=0)throw new IllegalArgumentException("Embedded GLB required");
            stage="ASSET_RESOURCES";resources.loadResources(next);
            stage="ASSET_TRANSFORMS";
            TransformManager tm=engine.getTransformManager();
            for(int i=0;i<data.nodes.length;i++){
                int e=next.getFirstEntityByName(data.nodes[i].id);
                if(e!=0)nextInstances[i]=tm.getInstance(e);
            }
            if(data.imported){
                stage="ASSET_BOUNDS";Box box=next.getBoundingBox();float[] c=box.getCenter(),h=box.getHalfExtent();
                double r=Math.hypot(Math.hypot(h[0],h[1]),h[2]);
                if(!Double.isFinite(r)||r<=0||r>1e6||!Float.isFinite(c[0]+c[1]+c[2]))throw new IllegalArgumentException("asset bounds");
                System.arraycopy(c,0,data.center,0,3);data.radius=(float)r;data.measuredImportBounds=true;
                // Obtain animator before releasing the original glTF source. Only an already
                // locally validated embedded asset can arrive here; stage never resolves URIs.
                stage="ASSET_ANIMATION";FilamentInstance instance=next.getInstance();
                Animator a=instance.getAnimator();
                if(a!=null && a.getAnimationCount()>0) {
                    float length=a.getAnimationDuration(0);
                    if(Float.isFinite(length)&&length>0&&length<=86400) {nextClip=a;nextDuration=length;}
                }
                nextSkin=instance.getSkinCount()>0;
                if(nextClip!=null)nextClip.applyAnimation(0,0);
                if(nextSkin&&a!=null)a.updateBoneMatrices();
            }
            stage="ASSET_RELEASE_SOURCE";next.releaseSourceData();
            replacing=true;
            stage="REPLACE_ASSET";if(asset!=null){
                FilamentAsset old=asset;scene.removeEntities(old.getEntities());
                // Remove Java ownership before native destroy: if it raises
                // after partially destroying old, close must not double-destroy.
                asset=null;loader.destroyAsset(old);
            }
            stage="ASSET_INSTANCING";engine.setAutomaticInstancingEnabled(data.mayInstance);
            stage="ASSET_ADD_ENTITIES";scene.addEntities(next.getEntities());
            asset=next;installed=true;instances=nextInstances;clip=nextClip;duration=nextDuration;skin=nextSkin;
            previousTime=Double.NaN;stage="ASSET_LOADED";
        }catch(RuntimeException|LinkageError error){
            if(!installed){
                Cleanup cleanup=new Cleanup();
                if(replacing)cleanup.run(()->scene.removeEntities(next.getEntities()));
                cleanup.run(()->loader.destroyAsset(next));
                if(cleanup.failure!=null&&cleanup.failure!=error)error.addSuppressed(cleanup.failure);
            }
            // A validation rejection before replacement leaves the old scene
            // usable. A failed actual replacement no longer does, so force the
            // caller's renderer-failure path rather than a stale "invalid" view.
            if(replacing&&error instanceof IllegalArgumentException)
                throw new IllegalStateException("Asset installation failed",error);
            throw error;
        }
    }
    boolean hasImportedClip(){return clip!=null;}
    boolean frame(long nanos,long presentationTag, UniversalPrepared model, UniversalOrbit orbit, boolean ortho,double time){
        stage="FRAME_CAMERA";double aspect=(double)width/Math.max(height,1),r=model.radius,d=orbit.distance(aspect);
        // World scale is arbitrary; move the near plane in when examining interiors.
        double near=Math.max(.00005,Math.min(d*.035,r*.025));
        double far=Math.max(near*10,d+Math.hypot(Math.hypot(orbit.x-model.center[0],orbit.y-model.center[1]),orbit.z-model.center[2])+r*5);
        if(ortho){double h=orbit.span/Math.min(1,aspect);camera.setProjection(Camera.Projection.ORTHO,-h*aspect,h*aspect,-h,h,near,far);}
        else camera.setProjection(42,aspect,near,far,Camera.Fov.VERTICAL);
        orbit.eye(aspect,eyePosition);camera.lookAt(eyePosition[0],eyePosition[1],eyePosition[2],orbit.x,orbit.y,orbit.z,0,1,0);
        stage="FRAME_ANIMATION";if(clip!=null && previousTime!=time){
            clip.applyAnimation(0,(float)(time%duration));if(skin)clip.updateBoneMatrices();
        }
        stage="FRAME_TRANSFORMS";if(asset!=null&&model.hasAnimation&&previousTime!=time&&instances.length==model.nodes.length){
            TransformManager tm=engine.getTransformManager();
            tm.openLocalTransformTransaction();
            for(int i=0;i<instances.length;i++)if(instances[i]!=0&&model.nodes[i].animated)
                tm.setTransform(instances[i],model.nodes[i].local);
            tm.commitLocalTransformTransaction();
        }
        previousTime=time;
        // Filament 1.75 FRenderer::beginFrame() consumes and clears mPresentationTime
        // inside beginFrameInternal (details/Renderer.cpp lines 434-444, 465-470).
        // Setting it after beginFrame tags the NEXT accepted frame, so the first LT
        // buffer receives an automatic timestamp and a later camera frame can move
        // the SurfaceTexture clock backwards. Set the tag before every attempt.
        // This enables paced mode; UniversalPresentation already admits only one
        // unlatched submission, so a slow consumer cannot accumulate queued frames.
        stage="FRAME_PRESENTATION_TIME";renderer.setPresentationTime(presentationTag);
        stage="FRAME_BEGIN";if(!renderer.beginFrame(swap,nanos)){stage="FRAME_SKIPPED";return false;}
        try{stage="FRAME_RENDER";renderer.render(view);}
        finally{renderer.endFrame();}
        stage="FRAME_SUBMITTED";return true;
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
    private static final class Cleanup {
        Throwable failure;
        void run(Runnable action){
            try{action.run();}catch(RuntimeException|LinkageError error){
                if(failure==null)failure=error;
                else if(failure!=error)failure.addSuppressed(error);
            }
        }
        void finish(){
            if(failure instanceof RuntimeException error)throw error;
            if(failure instanceof LinkageError error)throw error;
        }
    }
    public void close(){
        if(engine==null)return;
        Engine current=engine;engine=null;clip=null;duration=0;skin=false;
        Cleanup cleanup=new Cleanup();
        // Match Filament ModelViewer's detach-first order. The previous queue
        // must release the native window before other renderer resources and
        // before UniversalSurface releases its Android Surface.
        SwapChain oldSwap=swap;swap=null;
        if(oldSwap!=null){cleanup.run(()->current.destroySwapChain(oldSwap));cleanup.run(current::flushAndWait);}
        // Do not let a failure during partially initialized resource cleanup
        // orphan every following native handle (especially the Engine).
        FilamentAsset oldAsset=asset;asset=null;
        if(oldAsset!=null){cleanup.run(()->scene.removeEntities(oldAsset.getEntities()));cleanup.run(()->loader.destroyAsset(oldAsset));}
        if(resources!=null){cleanup.run(resources::destroy);resources=null;}
        if(loader!=null){cleanup.run(loader::destroy);loader=null;}
        if(materials!=null){cleanup.run(materials::destroyMaterials);cleanup.run(materials::destroy);materials=null;}
        com.google.android.filament.View oldView=view;view=null;
        if(oldView!=null)cleanup.run(()->current.destroyView(oldView));
        Renderer oldRenderer=renderer;renderer=null;
        if(oldRenderer!=null)cleanup.run(()->current.destroyRenderer(oldRenderer));
        Scene oldScene=scene;scene=null;
        if(oldScene!=null)cleanup.run(()->current.destroyScene(oldScene));
        IndirectLight oldAmbient=ambient;ambient=null;
        if(oldAmbient!=null)cleanup.run(()->current.destroyIndirectLight(oldAmbient));
        int oldLight=light;light=0;
        if(oldLight!=0){cleanup.run(()->current.destroyEntity(oldLight));cleanup.run(()->current.getEntityManager().destroy(oldLight));}
        int oldEye=eye;eye=0;
        if(oldEye!=0){cleanup.run(()->current.destroyCameraComponent(oldEye));cleanup.run(()->current.getEntityManager().destroy(oldEye));}
        cleanup.run(current::destroy);
        cleanup.finish();
    }
}
