package org.circus.core;

import java.util.*;

/** One supplied Chinese patch encoded two ASCII spaces as NUL inside a4B
 * body. Preserve byte offsets and original files; normalize only the exact
 * observed whole source and restore those two spaces only at its real body. */
public final class CdcdChineseScriptRepair {
    public static final String ORIGINAL_SHA256="43d10bef7661bc42666b273cea3f3799b6e476497f58326fb84b55cc9899e764";
    public static final String NORMALIZED_SHA256="4031f2feeb0154dddc874850f201377d2567ef557053b53ca2fc40553a528de3";
    private static final byte[] BODY={(byte)0xa1,(byte)0xb8,'y','o','u','$','a','r','e','$','f','i','n','i','s','h',(byte)0xa3,(byte)0xa1,(byte)0xa1,(byte)0xb9};
    private CdcdChineseScriptRepair(){}
    private static boolean target(String name){return name.equalsIgnoreCase("KU_002_b")||name.equalsIgnoreCase("KU_002_b.mes");}
    public static byte[] normalize(String name,byte[] original){
        if(!target(name)||original.length<=0xafa||!ORIGINAL_SHA256.equals(Binary.sha256(original)))return original;
        if(original[0xae2]!=0x4b||original[0xae8]!=0||original[0xaec]!=0||original[0xaf7]!=0||original[0xaf8]!=7||original[0xaf9]!=0||original[0xafa]!=0)throw new IllegalStateException("CDCD trusted repair context mismatch");
        byte[] copy=original.clone();copy[0xae8]=4;copy[0xaec]=4;return copy;
    }
    public static byte[] display(String name,String normalizedSha,int offset,byte[] decoded){
        if(!target(name)||offset!=0xae2||!NORMALIZED_SHA256.equals(normalizedSha)||!Arrays.equals(BODY,decoded))return decoded;
        byte[] result=decoded.clone();result[5]=32;result[9]=32;return result;
    }
}
