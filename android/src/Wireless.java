package org.dotabyss.player;

import android.os.Build;
import android.security.keystore.*;
import io.github.muntashirakon.adb.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.Certificate;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Only loopback connections. No caller-supplied paths or commands. */
final class Wireless extends AbsAdbConnectionManager implements CacheAccess {
    private static final String ALIAS="dotabyss.wireless.tls";
    private static final Pattern DIRECTORY=Pattern.compile("[a-zA-Z0-9_-]+");
    private static final Pattern HASH=Pattern.compile("[a-f0-9]{32}");
    private final Certificate cert;
    private final PrivateKey key;
    private final Map<String,Map<String,String>> files=new HashMap<>();

    Wireless() throws Exception {
        setApi(Build.VERSION.SDK_INT);
        setTimeout(12,TimeUnit.SECONDS);
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if(!ks.containsAlias(ALIAS)){
            KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
            gen.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                .setKeySize(2048).setDigests("SHA-256","SHA-384","SHA-512","NONE")
                // Conscrypt encodes TLS 1.3 RSA-PSS before invoking the Keystore signing primitive.
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setSignaturePaddings("PKCS1","PSS").build());
            gen.generateKeyPair();
        }
        key=(PrivateKey)ks.getKey(ALIAS,null);
        cert=ks.getCertificate(ALIAS);
    }
    @Override protected String getDeviceName(){return "DotAbyss";}
    @Override protected PrivateKey getPrivateKey(){return key;}
    @Override protected Certificate getCertificate(){return cert;}

    public List<String> sources()throws IOException{
        files.clear();
        List<String> result=new ArrayList<>();
        String candidates=lines("pm list packages --user current | while read -r entry; do "+
            "pkg=${entry#package:}; base=/sdcard/Android/data/$pkg/files; "+
            "[ -d \"$base/com.unity.addressables\" ] && [ -d \"$base/UnityCache/Shared\" ] && echo \"$pkg\"; done");
        for(String name:candidates.split("\n"))if(CacheAccess.validPackage(name))result.add(name);
        return result;
    }
    private String root(String name)throws IOException{
        if(!CacheAccess.validPackage(name))throw new IOException("无效包名");
        return "/sdcard/Android/data/"+name+"/files/";
    }
    // The ADB stream may report a pending close while its final packet is queued.
    // Read the advertised byte count for files, and a NUL terminator for listings.
    private byte[] file(String path) throws IOException {
        String length=lines("stat -c %s "+path);
        if(!length.matches("[0-9]{1,8}"))throw new IOException("缓存文件不存在");
        int size=Integer.parseInt(length);
        UnityBundle.check(size>0 && size<=UnityBundle.LIMIT);
        try(AdbStream stream=openStream("exec:cat "+path)){
            byte[] data=new byte[size];
            for(int offset=0;offset<size;){
                int n=stream.read(data,offset,size-offset);
                if(n<=0)throw new EOFException();
                offset+=n;
            }
            return data;
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
    }
    private String lines(String command)throws IOException{
        try(AdbStream stream=openStream("exec:"+command+"; printf '\\000'")){
            ByteArrayOutputStream result=new ByteArrayOutputStream();
            byte[] chunk=new byte[65536];
            while(true){
                int n=stream.read(chunk,0,chunk.length);
                if(n<=0)throw new EOFException();
                if(result.size()+n>(16<<20))throw new IOException("缓存目录过大");
                boolean end=chunk[n-1]==0;
                result.write(chunk,0,end?n-1:n);
                if(end)return result.toString("UTF-8").trim();
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
    }
    public byte[] catalog(String i)throws IOException{
        String base=root(i)+"com.unity.addressables/";
        String path=lines("ls -t "+base+"*.bin 2>/dev/null | head -1");
        if(path.isEmpty())return null;
        if(!path.startsWith(base)||!path.substring(base.length()).matches("-?\\d+\\.bin"))
            throw new IOException("目录文件异常");
        // Reject unrelated Unity games before transferring their catalog.
        if(lines("grep -aFq hmr_ "+path+" 2>/dev/null && echo yes").isEmpty())return null;
        return file(path);
    }
    public Set<String> hashes(String i)throws IOException{
        String base=root(i)+"UnityCache/Shared/";
        Map<String,String> all=new HashMap<>();
        for(String path:lines("find "+base+" -type f \\( -name __data -o -name 'bgm*.awb_*' \\) 2>/dev/null").split("\n")){
            if(!path.startsWith(base))continue;
            String[] parts=path.substring(base.length()).split("/");
            if(parts.length==3 && DIRECTORY.matcher(parts[0]).matches() &&
                HASH.matcher(parts[1]).matches() &&
                (parts[2].equals("__data") || parts[2].matches("bgm[0-9]+\\.awb_"+parts[1])))all.put(parts[1],path);
        }
        files.put(i,all);
        return all.keySet();
    }
    public byte[] translation(String source,String id)throws IOException{
        if(!id.matches("[0-9]{10,11}"))throw new IOException();
        String path=root(source)+"MelonLoader/UserData/AbyssMod/translations/novels/hmr_"+id+"/zh_Hans.json";
        String size=lines("stat -c %s "+path+" 2>/dev/null");
        if(!size.matches("[0-9]{1,7}")||Integer.parseInt(size)>1024*1024)return null;
        return file(path);
    }
    public byte[] bundle(String i,String hash)throws IOException{
        String path=files.get(i).get(hash);
        if(path==null)throw new IOException("缓存已变化，请重新扫描");
        return file(path);
    }
}
