package dev.arrow.apk.drawing;

import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;
import java.util.Base64;
import java.util.zip.*;
import java.io.*;
import java.security.MessageDigest;
import org.json.*;

public final class UniversalAssetGuardSelfTest {
    private static int passed;
    static void ok(boolean cond){if(!cond)throw new AssertionError("Asset check "+passed);passed++;}
    static void deny(byte[] bytes){try{UniversalAssetGuard.inspect(bytes);throw new AssertionError("Accepted invalid asset at check "+passed);}
        catch(IllegalArgumentException expected){passed++;}}
    static byte[] str(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static void chunk(DataOutputStream o,String kind,byte[] bytes)throws IOException{
        byte[] name=kind.getBytes(StandardCharsets.US_ASCII);CRC32 crc=new CRC32();crc.update(name);crc.update(bytes);
        o.writeInt(bytes.length);o.write(name);o.write(bytes);o.writeInt((int)crc.getValue());
    }
    static byte[] png(int w,int h,int color,byte[] raw)throws Exception{
        ByteArrayOutputStream whole=new ByteArrayOutputStream(),z=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(whole);
        out.writeLong(0x89504e470d0a1a0aL);ByteBuffer ih=ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN);
        ih.putInt(w).putInt(h).put((byte)8).put((byte)color).put((byte)0).put((byte)0).put((byte)0);chunk(out,"IHDR",ih.array());
        if(color==3)chunk(out,"PLTE",new byte[]{0,0,0,-1,-1,-1});
        try(DeflaterOutputStream d=new DeflaterOutputStream(z)){d.write(raw);}chunk(out,"IDAT",z.toByteArray());chunk(out,"IEND",new byte[0]);
        return whole.toByteArray();
    }
    static String textured(String src,byte[] bin,byte[] image)throws Exception{
        JSONObject doc=new JSONObject(src);int off=(bin.length+3)&~3;byte[] data=Arrays.copyOf(bin,off+image.length);
        System.arraycopy(image,0,data,off,image.length);
        doc.getJSONArray("buffers").getJSONObject(0).put("byteLength",data.length).put("uri","data:application/octet-stream;base64,"+Base64.getEncoder().encodeToString(data));
        JSONArray views=doc.getJSONArray("bufferViews");int i=views.length();views.put(new JSONObject().put("buffer",0).put("byteOffset",off).put("byteLength",image.length));
        doc.put("images",new JSONArray().put(new JSONObject().put("bufferView",i).put("mimeType","image/png")));
        doc.put("textures",new JSONArray().put(new JSONObject().put("source",0)));
        doc.getJSONArray("materials").getJSONObject(0).getJSONObject("pbrMetallicRoughness").put("baseColorTexture",new JSONObject().put("index",0));return doc.toString();
    }
    static JSONObject tiled(String src,byte[] base,byte[] image)throws Exception{
        JSONObject doc=new JSONObject(textured(src,base,image));String ext="KHR_texture_basisu";
        doc.put("extensionsUsed",new JSONArray().put(ext)).put("extensionsRequired",new JSONArray().put(ext));
        doc.getJSONArray("images").getJSONObject(0).put("mimeType","image/ktx2");
        doc.put("samplers",new JSONArray().put(new JSONObject().put("minFilter",9728)));
        doc.getJSONArray("textures").put(0,new JSONObject().put("sampler",0).put("extensions",new JSONObject().put(ext,new JSONObject().put("source",0))));
        return doc;
    }
    public static void main(String[] args)throws Exception{
        String b=UniversalGeometrySelfTest.node("box","box",null,true,0),
            scene=UniversalGeometrySelfTest.scene(b.replace("\"visible\":true","\"visible\":true,\"spin\":[0,90,0]"));
        byte[] raw=UniversalGlb.encodeForExport(scene,1);
        UniversalAssetGuard.Verified validated=UniversalAssetGuard.inspect(raw);
        ok(validated.meshes==1&&validated.triangles==12);
        ok(UniversalAssetGuard.inspect(validated.glb).triangles==12);
        JSONObject root=UniversalGeometrySelfTest.json(raw);
        int at=28+ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).getInt(12);
        int len=root.getJSONArray("buffers").getJSONObject(0).getInt("byteLength");
        byte[] payload=Arrays.copyOfRange(raw,at,at+len);
        String prefix="data:application/octet-stream;base64,";
        root.getJSONArray("buffers").getJSONObject(0).put("uri",prefix+Base64.getEncoder().encodeToString(payload));
        String src=root.toString();
        ok(UniversalAssetGuard.inspect(str(src)).triangles==12);
        for(String target:new String[]{"https://example.invalid/a.bin","content://documents/1","file:///tmp/a.bin","../asset.bin","data:text/html;base64,PHNjcmlwdD4="}){
            JSONObject j=new JSONObject(src);j.getJSONArray("buffers").getJSONObject(0).put("uri",target);deny(str(j.toString()));}
        JSONObject j=new JSONObject(src);j.put("images",new JSONArray().put(new JSONObject().put("uri","https://example.invalid/tex.png")));deny(str(j.toString()));
        j=new JSONObject(src);j.put("extensionsRequired",new JSONArray().put("unavailable"));deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("bufferViews").getJSONObject(0).put("byteOffset",Integer.MAX_VALUE);deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("bufferViews").getJSONObject(0).put("byteStride",3);deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("accessors").getJSONObject(0).put("count",Integer.MAX_VALUE);deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("accessors").getJSONObject(0).put("type","MAT4");deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("accessors").getJSONObject(0).put("sparse",new JSONObject());deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("accessors").getJSONObject(0).put("min",new JSONArray("[-99,-99,-99]"));deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("nodes").getJSONObject(1).put("children",new JSONArray().put(0));deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("nodes").getJSONObject(0).put("rotation",new JSONArray("[9,0,0,0]"));deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("nodes").getJSONObject(0).getJSONArray("children").put(1);deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives").getJSONObject(0).put("mode",0);deny(str(j.toString()));
        j=new JSONObject(src);j.getJSONArray("animations").getJSONObject(0).getJSONArray("channels").getJSONObject(0).getJSONObject("target").put("path","weights");deny(str(j.toString()));
        byte[] invalid=raw.clone();ByteBuffer.wrap(invalid).order(ByteOrder.LITTLE_ENDIAN).putInt(8,24);deny(invalid);
        invalid=raw.clone();ByteBuffer.wrap(invalid).order(ByteOrder.LITTLE_ENDIAN).putInt(at,0x7fc00000);deny(invalid);
        JSONArray views=root.getJSONArray("bufferViews");
        int idxView=root.getJSONArray("accessors").getJSONObject(3).getInt("bufferView");
        invalid=raw.clone();ByteBuffer.wrap(invalid).order(ByteOrder.LITTLE_ENDIAN).putShort(at+views.getJSONObject(idxView).getInt("byteOffset"),(short)65535);deny(invalid);
        deny(str("{\"foo\":"+"[".repeat(10000)+"1"+"]".repeat(10000)+"}"));deny(new byte[UniversalAssetGuard.MAX_INPUT+1]);deny(Arrays.copyOf(raw,raw.length-1));deny(new byte[]{(byte)0x80});
        byte[] rgb=png(2,1,2,new byte[]{0,(byte)255,0,0,0,(byte)255,0});
        byte[] kt=Base64.getMimeDecoder().decode(Files.readAllBytes(Path.of("qa/universal-3d/engineering-palette.ktx2.b64")));
        JSONObject tile=tiled(src,payload,kt);UniversalAssetGuard.Verified tiles=UniversalAssetGuard.inspect(str(tile.toString()));
        ok(UniversalAssetGuard.inspect(tiles.glb).triangles==12);
        String paletteOutput=System.getenv("ARROW_TEST_PALETTE_GLB");if(paletteOutput!=null)Files.write(Path.of(paletteOutput),tiles.glb);
        // Another solid-color tile palette, not authenticated via a fixed sample digest.
        byte[] other=kt.clone();other[257]^=1;ok(UniversalAssetGuard.inspect(str(tiled(src,payload,other).toString())).meshes==1);
        for(int i:new int[]{0,12,20,28,32,36,40,44,48,52,56,60,64,72,80,88,96,116,128,156,167,256,260,271}){
            byte[] malformed=kt.clone();malformed[i]^=i==260?(byte)0x10:1;deny(str(tiled(src,payload,malformed).toString()));}
        deny(str(tiled(src,payload,Arrays.copyOf(kt,kt.length-1)).toString()));
        JSONObject broken=tiled(src,payload,kt);broken.remove("extensionsUsed");deny(str(broken.toString()));
        broken=tiled(src,payload,kt);broken.getJSONArray("textures").getJSONObject(0).put("source",0);deny(str(broken.toString()));
        broken=tiled(src,payload,kt);broken.getJSONArray("materials").getJSONObject(0).put("normalTexture",new JSONObject().put("index",0));deny(str(broken.toString()));
        broken=tiled(src,payload,kt);broken.getJSONArray("samplers").getJSONObject(0).put("minFilter",9987);deny(str(broken.toString()));
        broken=tiled(src,payload,rgb);deny(str(broken.toString()));
        String tex=textured(src,payload,rgb);ok(UniversalAssetGuard.inspect(str(tex)).triangles==12);
        ok(UniversalAssetGuard.inspect(str(textured(src,payload,png(2,1,3,new byte[]{0,1,0})))).meshes==1);
        deny(str(textured(src,payload,png(2,1,3,new byte[]{0,2,2})))); // invalid palette entries
        deny(str(textured(src,payload,png(99999,1,2,new byte[1]))));
        deny(str(textured(src,payload,png(1,1,2,new byte[32_000])))); // excess decompressed output
        deny(str(textured(src,payload,png(1,1,2,new byte[]{5,0,0,0}))));
        rgb[32]^=1;deny(str(textured(src,payload,rgb))); // chunk CRC
        j=new JSONObject(tex);j.getJSONArray("textures").getJSONObject(0).put("source",99);deny(str(j.toString()));
        j=new JSONObject(tex);j.getJSONArray("images").getJSONObject(0).put("mimeType","image/jpeg");deny(str(j.toString()));
        j=new JSONObject(tex);j.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives").getJSONObject(0).getJSONObject("attributes").remove("TEXCOORD_0");deny(str(j.toString()));
        deny(str(src.replaceFirst("\\{","{\"asset\":null,")));
        deny(str(src+" trailing"));deny(str("// comment\n"+src));
        Path fixture=Path.of("mobile/modules/arrow-drawing-board/android/src/main/assets/catalog/rotation-axes.gltf");
        byte[] sample=Files.readAllBytes(fixture);
        ok(java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sample)).equals("e03c667bb6c00f44d3172d5219adb3e406c4428fa5aaf275e8b45e6589795427"));
        UniversalAssetGuard.Verified catalog=UniversalAssetGuard.inspect(sample);ok(catalog.meshes==13&&catalog.triangles==524);
        byte[] rig=Files.readAllBytes(Path.of("mobile/modules/arrow-drawing-board/android/src/main/assets/catalog/joint-animation.gltf"));
        ok(java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(rig)).equals("ab50835c678af3c6eb4335ba0a50d462300ee198fe307dbf886e74d6a2501ff9"));
        UniversalAssetGuard.Verified skin=UniversalAssetGuard.inspect(rig);ok(skin.meshes==1&&skin.triangles==8);
        ok(UniversalAssetGuard.inspect(skin.glb).triangles==8);
        String skinSrc=new String(rig,java.nio.charset.StandardCharsets.UTF_8);
        j=new JSONObject(skinSrc);j.getJSONArray("skins").getJSONObject(0).put("joints",new JSONArray("[1,1]"));deny(str(j.toString()));
        j=new JSONObject(skinSrc);j.getJSONArray("skins").getJSONObject(0).put("joints",new JSONArray("[1]"));deny(str(j.toString()));
        j=new JSONObject(skinSrc);j.getJSONArray("skins").getJSONObject(0).put("skeleton",0);deny(str(j.toString()));
        j=new JSONObject(skinSrc);j.getJSONArray("nodes").getJSONObject(0).remove("skin");deny(str(j.toString()));
        j=new JSONObject(skinSrc);j.getJSONArray("meshes").getJSONObject(0).getJSONArray("primitives").getJSONObject(0).getJSONObject("attributes").remove("WEIGHTS_0");deny(str(j.toString()));
        j=new JSONObject(skinSrc);j.getJSONArray("nodes").getJSONObject(2).put("scale",new JSONArray("[100,1,1]"));deny(str(j.toString()));
        j=new JSONObject(skinSrc);j.getJSONArray("skins").put(j.getJSONArray("skins").getJSONObject(0));deny(str(j.toString()));
        JSONObject gl=UniversalGeometrySelfTest.json(skin.glb);int dataAt=28+ByteBuffer.wrap(skin.glb).order(ByteOrder.LITTLE_ENDIAN).getInt(12);
        for(int index:new int[]{2,3,4}){
            JSONObject ac=gl.getJSONArray("accessors").getJSONObject(index),vv=gl.getJSONArray("bufferViews").getJSONObject(ac.getInt("bufferView"));
            int off=dataAt+vv.optInt("byteOffset",0)+ac.optInt("byteOffset",0);
            byte[] mal=skin.glb.clone();ByteBuffer edit=ByteBuffer.wrap(mal).order(ByteOrder.LITTLE_ENDIAN);
            if(index==2)edit.putShort(off,(short)63); // actual skeleton has only two joints
            if(index==3)edit.putFloat(off,.1f); // normalized weights must sum to one
            if(index==4)edit.putFloat(off,0); // singular inverse bind
            deny(mal);
        }
        if(args.length>1)Files.write(Path.of(args[1]),skin.glb);
        if(args.length>0){UniversalAssetGuard.Verified independent=UniversalAssetGuard.inspect(Files.readAllBytes(Path.of(args[0])));
            ok(independent.meshes==1&&independent.triangles==12);}
        System.out.println("PASS "+passed+" GLB/glTF local import, independent structure checks, bounded geometry, blocked references, transform/material/animation validation and corruption cases");
    }
}
