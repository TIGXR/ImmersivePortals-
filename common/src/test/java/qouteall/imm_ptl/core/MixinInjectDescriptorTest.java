package qouteall.imm_ptl.core;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every {@code @Inject} handler across core, peripheral, q_misc_util, and dimlib
 * matches the exact parameter and return descriptors of its live MC 26.4 target method/constructor.
 */
class MixinInjectDescriptorTest {
    private static final String CI_DESC = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final String CIR_DESC = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";

    @Test
    void allRequiredInjectHandlersMatchLiveMinecraftMethodDescriptors() throws IOException {
        ClassLoader cl = MixinInjectDescriptorTest.class.getClassLoader();
        List<String> failures = new ArrayList<>();
        int checkedHandlers = 0;

        for (String config : List.of(
            "imm_ptl.mixins.json",
            "imm_ptl_peripheral.mixins.json",
            "q_misc_util.mixins.json",
            "dimlib.mixins.json"
        )) {
            try (InputStream is = cl.getResourceAsStream(config)) {
                assertNotNull(is, "Missing mixin config on test classpath: " + config);
                String json = new String(is.readAllBytes(), StandardCharsets.UTF_8);
                for (String mixinInternal : parseMixinClasses(json)) {
                    ClassNode mixinNode = readClass(cl, mixinInternal);
                    assertNotNull(mixinNode, "Missing compiled mixin class: " + mixinInternal);

                    AnnotationNode mixinAnn = findAnnotation(mixinNode, "Lorg/spongepowered/asm/mixin/Mixin;");
                    if (mixinAnn == null) {
                        continue;
                    }
                    List<String> targets = extractTargets(mixinAnn);
                    for (String target : targets) {
                        ClassNode targetNode = readClass(cl, target);
                        if (targetNode == null) {
                            failures.add("Missing target class " + target + " for " + mixinInternal);
                            continue;
                        }
                        for (MethodNode handler : mixinNode.methods) {
                            AnnotationNode injectAnn = findAnnotation(handler, "Lorg/spongepowered/asm/mixin/injection/Inject;");
                            if (injectAnn == null) {
                                continue;
                            }
                            Object reqObj = getAnnValue(injectAnn, "require");
                            if (reqObj instanceof Integer ri && ri == 0) {
                                continue;
                            }
                            for (String methodSpec : getStringList(getAnnValue(injectAnn, "method"))) {
                                List<MethodNode> candidates = findTargetMethods(targetNode, methodSpec);
                                if (candidates.isEmpty()) {
                                    failures.add(mixinInternal + "." + handler.name + " -> missing target " + target + "." + methodSpec);
                                    continue;
                                }
                                checkedHandlers++;
                                boolean matched = false;
                                List<String> reasons = new ArrayList<>();
                                for (MethodNode cand : candidates) {
                                    String err = validateInjectSignature(handler, cand, injectAnn);
                                    if (err == null) {
                                        matched = true;
                                        break;
                                    }
                                    reasons.add(cand.name + cand.desc + ": " + err);
                                }
                                if (!matched) {
                                    failures.add(
                                        mixinInternal + "." + handler.name + handler.desc
                                            + " -> " + target + "." + methodSpec + " | " + reasons
                                    );
                                }
                            }
                        }
                    }
                }
            }
        }

        assertTrue(checkedHandlers > 100, "Expected >100 @Inject handlers audited, checked " + checkedHandlers);
        assertEquals(List.of(), failures, "Found @Inject descriptor mismatches:\n" + String.join("\n", failures));
    }

    private static String validateInjectSignature(MethodNode handler, MethodNode target, AnnotationNode injectAnn) {
        if (Type.getReturnType(handler.desc).getSort() != Type.VOID) {
            return "non-void return";
        }
        boolean targetStatic = (target.access & Opcodes.ACC_STATIC) != 0;
        boolean handlerStatic = (handler.access & Opcodes.ACC_STATIC) != 0;
        if (targetStatic && !handlerStatic) {
            return "target is static but handler is instance";
        }
        Type[] hArgs = Type.getArgumentTypes(handler.desc);
        Type[] tArgs = Type.getArgumentTypes(target.desc);
        Type tRet = Type.getReturnType(target.desc);

        int ciIndex = -1;
        boolean isCir = false;
        for (int i = 0; i < hArgs.length; i++) {
            if (isSugarParam(handler, i)) {
                continue;
            }
            String d = hArgs[i].getDescriptor();
            if (CI_DESC.equals(d)) {
                ciIndex = i;
                isCir = false;
                break;
            }
            if (CIR_DESC.equals(d)) {
                ciIndex = i;
                isCir = true;
                break;
            }
        }
        if (ciIndex < 0) {
            return "missing CallbackInfo/CallbackInfoReturnable";
        }
        if (tRet.getSort() == Type.VOID && isCir) {
            return "void target with CallbackInfoReturnable";
        }
        if (tRet.getSort() != Type.VOID && !isCir) {
            return "non-void target with CallbackInfo";
        }

        List<Type> prefix = new ArrayList<>();
        for (int i = 0; i < ciIndex; i++) {
            if (!isSugarParam(handler, i)) {
                prefix.add(hArgs[i]);
            }
        }
        if (!prefix.isEmpty()) {
            if (prefix.size() != tArgs.length) {
                return "param count " + prefix.size() + " != target " + tArgs.length + " " + Arrays.toString(tArgs);
            }
            for (int i = 0; i < tArgs.length; i++) {
                if (!prefix.get(i).equals(tArgs[i])) {
                    return "param[" + i + "] " + prefix.get(i) + " != " + tArgs[i];
                }
            }
        }
        return null;
    }

    private static boolean isSugarParam(MethodNode m, int idx) {
        for (List<AnnotationNode>[] table : new List[][]{m.visibleParameterAnnotations, m.invisibleParameterAnnotations}) {
            if (table != null && idx < table.length && table[idx] != null) {
                for (AnnotationNode pa : table[idx]) {
                    if (pa.desc.startsWith("Lcom/llamalad7/mixinextras/sugar/")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static List<MethodNode> findTargetMethods(ClassNode cn, String spec) {
        String s = spec;
        int semi = s.indexOf(';');
        if (semi >= 0 && s.startsWith("L")) {
            s = s.substring(semi + 1);
        }
        String name = s;
        String desc = null;
        int paren = s.indexOf('(');
        if (paren >= 0) {
            name = s.substring(0, paren);
            desc = s.substring(paren);
        }
        List<MethodNode> out = new ArrayList<>();
        for (MethodNode m : cn.methods) {
            if (m.name.equals(name) && (desc == null || m.desc.equals(desc))) {
                out.add(m);
            }
        }
        return out;
    }

    private static List<String> parseMixinClasses(String json) {
        List<String> out = new ArrayList<>();
        Matcher pm = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        if (!pm.find()) {
            return out;
        }
        String pkg = pm.group(1);
        for (String section : new String[]{"mixins", "client", "server"}) {
            Matcher sm = Pattern.compile("\"" + section + "\"\\s*:\\s*\\[([^\\]]*)\\]", Pattern.DOTALL).matcher(json);
            if (sm.find()) {
                Matcher em = Pattern.compile("\"([^\"]+)\"").matcher(sm.group(1));
                while (em.find()) {
                    out.add((pkg + "." + em.group(1)).replace('.', '/'));
                }
            }
        }
        return out;
    }

    private static ClassNode readClass(ClassLoader cl, String internalName) throws IOException {
        try (InputStream is = cl.getResourceAsStream(internalName + ".class")) {
            if (is == null) {
                return null;
            }
            ClassNode cn = new ClassNode();
            new ClassReader(is).accept(cn, 0);
            return cn;
        }
    }

    private static AnnotationNode findAnnotation(ClassNode cn, String desc) {
        return findAnnotation(cn.visibleAnnotations, cn.invisibleAnnotations, desc);
    }

    private static AnnotationNode findAnnotation(MethodNode mn, String desc) {
        return findAnnotation(mn.visibleAnnotations, mn.invisibleAnnotations, desc);
    }

    private static AnnotationNode findAnnotation(
        List<AnnotationNode> vis,
        List<AnnotationNode> invis,
        String desc
    ) {
        if (vis != null) {
            for (AnnotationNode a : vis) {
                if (desc.equals(a.desc)) {
                    return a;
                }
            }
        }
        if (invis != null) {
            for (AnnotationNode a : invis) {
                if (desc.equals(a.desc)) {
                    return a;
                }
            }
        }
        return null;
    }

    private static Object getAnnValue(AnnotationNode ann, String key) {
        if (ann.values == null) {
            return null;
        }
        for (int i = 0; i < ann.values.size(); i += 2) {
            if (key.equals(ann.values.get(i))) {
                return ann.values.get(i + 1);
            }
        }
        return null;
    }

    private static List<String> getStringList(Object val) {
        List<String> out = new ArrayList<>();
        if (val instanceof String s) {
            out.add(s);
        }
        else if (val instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof String s) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    private static List<String> extractTargets(AnnotationNode mixinAnn) {
        List<String> targets = new ArrayList<>();
        Object val = getAnnValue(mixinAnn, "value");
        if (val instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof Type t) {
                    targets.add(t.getInternalName());
                }
            }
        }
        for (String s : getStringList(getAnnValue(mixinAnn, "targets"))) {
            targets.add(s.replace('.', '/'));
        }
        return targets;
    }
}
