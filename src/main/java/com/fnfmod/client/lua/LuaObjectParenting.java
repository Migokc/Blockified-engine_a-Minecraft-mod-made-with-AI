package com.fnfmod.client.lua;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.luaj.vm2.*;
import org.luaj.vm2.lib.VarArgFunction;
import java.util.*;

/** Transform-only hierarchy: children remain independent layers, not flattened group pixels. */
public final class LuaObjectParenting {
    private LuaObjectParenting() {}
    public interface Host {
        LuaTable data(String id);
        String space(String id);
        Matrix4f transform(String id);
        void position(String id, double x, double y, double z);
        void localTransform(String id, Matrix4f matrix);
        double width(String id);
        double height(String id);
        /** Gameplay-only BBS bone hooks. Menu Lua has no performer-part provider. */
        default boolean hasCharacterPart(String character, String part) { return false; }
        default Matrix4f characterPartTransform(String character, String part) { return null; }
        default Matrix4f characterTransform(String character) { return null; }
    }
    public static void attach(Host host,String child,String parent,boolean keepPosition) {
        LuaTable c=host.data(child), p=host.data(parent);
        if(c==null || p==null) throw new LuaError("Parent and child must exist");
        if(!host.space(child).equals(host.space(parent))) throw new LuaError("Parent and child must use the same camera/space");
        Set<String> visited=new HashSet<>(); visited.add(child);
        for(String id=parent;!id.isBlank();) {
            if(!visited.add(id)) throw new LuaError("Cyclic object parenting");
            LuaTable item=host.data(id); id=item==null ? "" : item.get("parent").optjstring("");
        }
        Matrix4f old=keepPosition ? host.transform(child) : null;
        Matrix4f basis=host.transform(parent);
        c.set("parentCharacter",LuaValue.NIL);c.set("parentPart",LuaValue.NIL);
        clearPendingTransform(c);
        c.set("parent",parent);
        c.set("parentWidth",Math.max(.0001,host.width(parent)));
        c.set("parentHeight",Math.max(.0001,host.height(parent)));
        if(keepPosition) host.localTransform(child,new Matrix4f(basis).invert().mul(old));
        else host.position(child,0,0,0);
    }
    public static void attachCharacterPart(Host host,String child,String character,String part,
                                           boolean keepPosition) {
        LuaTable c=host.data(child);
        if(c==null) throw new LuaError("Unknown child: "+child);
        if(!"world".equalsIgnoreCase(host.space(child))) {
            throw new LuaError("BBS animation parts require a world-space object");
        }
        if(character==null || character.isBlank() || part==null || part.isBlank()
                || !host.hasCharacterPart(character,part)) {
            throw new LuaError("Unknown BBS character or animation part: "+character+" / "+part);
        }
        Matrix4f old=keepPosition?host.transform(child):null;
        Matrix4f basis=host.characterPartTransform(character,part);
        c.set("parent",LuaValue.NIL);c.set("parentWidth",LuaValue.NIL);c.set("parentHeight",LuaValue.NIL);
        c.set("parentCharacter",character);c.set("parentPart",part);
        if(keepPosition && old!=null && basis!=null) {
            clearPendingTransform(c);
            host.localTransform(child,new Matrix4f(basis).invert().mul(old));
        } else if(keepPosition && old!=null) {
            // onCreate can run before the first BBS render has populated its pose cache.
            // Preserve the current world transform and convert it to part-local space
            // when the first live bone matrix arrives.
            storePendingTransform(c,old);
        } else {
            clearPendingTransform(c);
            host.position(child,0,0,0);
        }
    }
    public static void detach(Host host,String child,boolean keepPosition) {
        LuaTable c=host.data(child); if(c==null) throw new LuaError("Unknown child: "+child);
        Matrix4f transform=keepPosition ? pendingTransform(c) : null;
        if(keepPosition && transform==null) transform=host.transform(child);
        c.set("parent",LuaValue.NIL); c.set("parentWidth",LuaValue.NIL); c.set("parentHeight",LuaValue.NIL);
        c.set("parentCharacter",LuaValue.NIL);c.set("parentPart",LuaValue.NIL);
        clearPendingTransform(c);
        if(keepPosition) host.localTransform(child,transform);
    }
    /** Converts a deferred keep-position attachment once BBS exposes its first pose. */
    public static void resolvePendingCharacterPart(Host host,String child,Matrix4f partTransform) {
        LuaTable c=host.data(child);
        if(c==null || partTransform==null) return;
        Matrix4f old=pendingTransform(c);
        if(old==null) return;
        host.localTransform(child,new Matrix4f(partTransform).invert().mul(old));
        clearPendingTransform(c);
    }
    public static Matrix4f pendingTransform(LuaTable data) {
        LuaValue value=data.get("parentPendingTransform");
        if(!value.istable()) return null;
        float[] elements=new float[16];
        LuaTable values=value.checktable();
        for(int i=0;i<elements.length;i++) elements[i]=(float)values.get(i+1).optdouble(0);
        return new Matrix4f().set(elements);
    }
    private static void storePendingTransform(LuaTable data,Matrix4f matrix) {
        float[] elements=new float[16];matrix.get(elements);
        LuaTable values=new LuaTable();
        for(int i=0;i<elements.length;i++) values.set(i+1,LuaValue.valueOf(elements[i]));
        data.set("parentPendingTransform",values);
    }
    private static void clearPendingTransform(LuaTable data) {
        data.set("parentPendingTransform",LuaValue.NIL);
    }
    private static String[] parseCharacterPart(LuaValue spec) {
        LuaTable table=spec.checktable();
        LuaValue character=table.next(LuaValue.NIL).arg1();
        if(character.isnil()) throw new LuaError("Character-part parent must contain one character-to-part entry");
        LuaValue part=table.get(character);
        if(!table.next(character).arg1().isnil()) {
            throw new LuaError("Character-part parent must contain exactly one character-to-part entry");
        }
        String characterTag=character.checkjstring();
        String partName=part.checkjstring();
        if(characterTag.isBlank() || partName.isBlank()) {
            throw new LuaError("Character and BBS part names cannot be blank");
        }
        return new String[]{characterTag,partName};
    }
    public static void install(Globals globals,Host host) {
        globals.set("setObjectParent",new VarArgFunction(){
            @Override public Varargs invoke(Varargs a) {
                String child=a.checkjstring(1);LuaValue parent=a.arg(2);boolean keep=a.optboolean(3,false);
                if(parent.istable()) {
                    String[] target=parseCharacterPart(parent);
                    attachCharacterPart(host,child,target[0],target[1],keep);
                } else attach(host,child,parent.checkjstring(),keep);
                return LuaValue.TRUE;
            }
        });
        globals.set("removeObjectParent",new VarArgFunction(){
            @Override public Varargs invoke(Varargs a) {
                detach(host,a.checkjstring(1),a.optboolean(2,true)); return LuaValue.TRUE;
            }
        });
        globals.set("getObjectParent",new VarArgFunction(){
            @Override public Varargs invoke(Varargs a) {
                LuaTable data=host.data(a.checkjstring(1));
                if(data==null) return LuaValue.NIL;
                String character=data.get("parentCharacter").optjstring("");
                if(!character.isBlank()) {
                    LuaTable parent=new LuaTable();parent.set(character,data.get("parentPart"));return parent;
                }
                return data.get("parent").optvalue(LuaValue.valueOf(""));
            }
        });
    }
    public static Vector3f rotation(Matrix4f matrix) {
        return matrix.getUnnormalizedRotation(new org.joml.Quaternionf()).normalize().getEulerAnglesXYZ(new Vector3f()).mul((float)(180/Math.PI));
    }
}
