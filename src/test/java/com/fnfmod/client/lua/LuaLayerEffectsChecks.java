package com.fnfmod.client.lua;

import org.joml.Matrix4f;
import org.luaj.vm2.*;
import org.luaj.vm2.lib.jse.JsePlatform;
import java.util.*;

/** Executable API/transform regression tests, also used without launching Minecraft. */
public final class LuaLayerEffectsChecks {
    private static void check(boolean ok,String message) { if(!ok) throw new AssertionError(message); }
    private static void close(double a,double b,String message) { check(Math.abs(a-b)<.0001,message+": "+a+" != "+b); }
    public static void main(String[] args) throws Exception {
        Map<String,LuaTable> objects=new HashMap<>();List<String> tweens=new ArrayList<>();
        Globals globals=JsePlatform.standardGlobals();
        LuaLayerEffects.install(globals,new LuaLayerEffects.Host(){
            public LuaTable data(String id){return objects.get(id);}
            public LuaTable create(String kind,String id,double x,double y,double w,double h){
                LuaTable d=new LuaTable();d.set("kind",kind);d.set("x",x);d.set("y",y);d.set("width",w);d.set("height",h);objects.put(id,d);return d;
            }
            public void tween(String tag,String id,String field,double to,double seconds,String easing){
                tweens.add(tag+":"+id+":"+field+":"+to+":"+seconds+":"+easing);
            }
        });
        globals.load("""
            makeLuaGradient('fade', 0, 0, 400, 200, 'linear', {
                {at=0, color='black', alpha=1}, {at=.5, color='#FF0000', alpha=.5}, {at=1, color='white', alpha=0}
            }, 90)
            makeLuaGradient('image', 10, 20)
            setObjectMask('image', 'fade', 'alpha')
            setBlendMode('image', 'overlay')
            setObjectClip('image', 'rounded', .1, .2, .8, .6, .05, .01)
            doTweenEffect('turn', 'fade', 'gradientAngle', 180, 2, 'expoOut')
            assert(not pcall(function() setObjectMask('fade','image') end))
            assert(not pcall(function() setObjectMask('image','missing') end))
            assert(not pcall(function() setBlendMode('image','garbage') end))
            assert(not pcall(function() doTweenEffect('x','fade','parent',1) end))
            makeLuaGroup('group')
            addToGroup('group','image')
            assert(not pcall(function() addToGroup('image','group') end))
            removeFromGroup('image')
            """).call();
        var fade=objects.get("fade");var image=objects.get("image");
        var stops=LuaLayerEffects.stops(fade);
        check(stops.size()==3,"multi-stop gradient");check(stops.get(0).color()==0,"black alpha mask remains black");
        close(stops.get(0).alpha(),1,"opaque black reveals in alpha mode");close(stops.get(2).alpha(),0,"transparent stop");
        check(LuaLayerEffects.hidden(fade),"mask-only source excluded from scene");
        check(image.get("maskMode").tojstring().equals("alpha"),"alpha default");
        close(LuaLayerEffects.number(image,"maskScaleX"),1,"mask scale default");
        check(tweens.equals(List.of("turn:fade:gradientAngle:180.0:2.0:expoOut")),"tween bridge");
        close(LuaLayerEffects.number(image,"clipWidth"),.8,"clip bounds");
        fade.set("gradientStops","");fade.set("gradientColor1",0xFF00FF);
        check(LuaLayerEffects.stops(fade).get(0).color()==0xFF00FF,"editor two-stop fallback");
        fade.set("gradientAngle",Double.NaN);close(LuaLayerEffects.number(fade,"gradientAngle"),0,"non-finite property sanitization");
        Map<String,Matrix4f> local=new HashMap<>();local.put("fade",new Matrix4f().translation(50,20,0).rotateZ((float)Math.PI/2));
        local.put("image",new Matrix4f().translation(120,30,0));
        Map<String,Matrix4f> parts=new HashMap<>();
        parts.put("boyfriend|Left; the Leg",new Matrix4f().translation(50,20,10));
        LuaObjectParenting.Host parentHost=new LuaObjectParenting.Host(){
            public LuaTable data(String id){return objects.get(id);}
            public String space(String id){return id.equals("partSprite")?"world":"screen";}
            public double width(String id){return 100;}public double height(String id){return 100;}
            public Matrix4f transform(String id){
                Matrix4f m=new Matrix4f(local.getOrDefault(id,new Matrix4f()));
                String character=data(id).get("parentCharacter").optjstring("");
                if(!character.isBlank()) return new Matrix4f(characterPartTransform(character,
                        data(id).get("parentPart").tojstring())).mul(m);
                String p=data(id).get("parent").optjstring("");
                return p.isBlank()?m:transform(p).mul(m);
            }
            public void position(String id,double x,double y,double z){local.put(id,new Matrix4f().translation((float)x,(float)y,(float)z));}
            public void localTransform(String id,Matrix4f m){local.put(id,new Matrix4f(m));}
            public boolean hasCharacterPart(String character,String part){return parts.containsKey(character+"|"+part);}
            public Matrix4f characterPartTransform(String character,String part){
                Matrix4f matrix=parts.get(character+"|"+part);return matrix==null?null:new Matrix4f(matrix);
            }
        };
        LuaObjectParenting.install(globals,parentHost);
        globals.load("setObjectParent('image','fade')").call();
        close(local.get("image").m30(),0,"attach X zero");close(local.get("image").m31(),0,"attach Y zero");
        close(parentHost.transform("image").m30(),50,"child at parent centre");
        parentHost.position("image",10,0,0);
        close(parentHost.transform("image").m31(),30,"local movement follows parent rotation");
        globals.load("assert(not pcall(function() setObjectParent('fade','image') end)); removeObjectParent('image')").call();
        close(parentHost.transform("image").m31(),30,"detach preserves world centre");
        globals.load("setObjectParent('image','fade',true)").call();
        close(parentHost.transform("image").m31(),30,"keep position attachment");
        check(globals.get("getObjectParent").call(LuaValue.valueOf("image")).tojstring().equals("fade"),"parent getter");

        LuaTable partChild = new LuaTable();
        partChild.set("parent", LuaValue.NIL);
        objects.put("partSprite", partChild);
        local.put("partSprite", new Matrix4f());
        LuaTable bbsPart = new LuaTable();
        bbsPart.set("boyfriend", "Left; the Leg");
        globals.get("setObjectParent").invoke(LuaValue.varargsOf(new LuaValue[]{
                LuaValue.valueOf("partSprite"), bbsPart
        }));
        check(partChild.get("parentCharacter").tojstring().equals("boyfriend"),
                "BBS character part parent tag");
        check(partChild.get("parentPart").tojstring().equals("Left; the Leg"),
                "BBS part name is preserved verbatim");
        close(parentHost.transform("partSprite").m30(),50,"part parent initial X");
        close(parentHost.transform("partSprite").m31(),20,"part parent initial Y");
        parts.put("boyfriend|Left; the Leg",new Matrix4f().translation(80,40,30));
        close(parentHost.transform("partSprite").m30(),80,"part parent follows animated X");
        close(parentHost.transform("partSprite").m31(),40,"part parent follows animated Y");
        LuaValue partGetter=globals.get("getObjectParent").call(LuaValue.valueOf("partSprite"));
        check(partGetter.istable() && partGetter.get("boyfriend").tojstring().equals("Left; the Leg"),
                "BBS parent getter returns the character-to-part map");
        globals.load("assert(not pcall(function() setObjectParent('image', {boyfriend='Left; the Leg'}) end))")
                .call();

        local.put("partSprite",new Matrix4f().translation(5,6,7));
        Matrix4f beforeKeep=new Matrix4f(parentHost.transform("partSprite"));
        globals.get("setObjectParent").invoke(LuaValue.varargsOf(new LuaValue[]{
                LuaValue.valueOf("partSprite"), bbsPart, LuaValue.TRUE
        }));
        close(parentHost.transform("partSprite").m30(),beforeKeep.m30(),"keep-position part attach X");
        close(parentHost.transform("partSprite").m31(),beforeKeep.m31(),"keep-position part attach Y");
        parts.put("boyfriend|Left; the Leg",new Matrix4f().translation(100,50,40));
        close(parentHost.transform("partSprite").m30(),105,"kept local X follows moved bone");
        close(parentHost.transform("partSprite").m31(),56,"kept local Y follows moved bone");
        globals.load("removeObjectParent('partSprite')").call();
        close(parentHost.transform("partSprite").m30(),105,"part detach preserves world X");
        close(parentHost.transform("partSprite").m31(),56,"part detach preserves world Y");
        check(!globals.load("pcall(function() setObjectParent('partSprite', {boyfriend='missing part'}) end)")
                .call().arg(1).toboolean(), "unknown animated part rejected");

        LuaMaskMapping same = LuaMaskMapping.between(new Matrix4f(), 100, 200,
                new Matrix4f(), 100, 200, 0, 0, 1, 1, 0);
        check(same != null, "same-space mask mapping");
        close(same.xx(), 1, "mask keeps target X pixels"); close(same.xy(), 0, "mask X/Y independence");
        close(same.yx(), 0, "mask Y/X independence"); close(same.yy(), 1, "mask keeps target Y pixels");
        close(same.tx(), 0, "same-position mask X"); close(same.ty(), 0, "same-position mask Y");
        LuaMaskMapping moved = LuaMaskMapping.between(new Matrix4f(), 100, 100,
                new Matrix4f().translation(25, 0, 0), 100, 100, 0, 0, 1, 1, 0);
        close(moved.xx(), 1, "moving mask does not resize target");
        close(moved.tx(), -.25, "independent mask position");
        LuaMaskMapping enlarged = LuaMaskMapping.between(new Matrix4f(), 100, 100,
                new Matrix4f().scale(2, 2, 1), 100, 100, 0, 0, 1, 1, 0);
        close(enlarged.xx(), .5, "mask object scale controls mask bounds");
        close(enlarged.tx(), .25, "scaled mask remains centered");
        System.out.println("Lua layer API and parenting checks passed.");
        if(Arrays.asList(args).contains("--gpu")) LuaLayerShaderChecks.run();
    }
}
