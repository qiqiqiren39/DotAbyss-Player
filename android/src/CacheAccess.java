package org.dotabyss.player;

import android.os.*;
import java.io.*;
import java.util.*;

/** Shizuku service. Only the two game caches can be opened, always read-only. */
public final class CacheAccess extends Binder {
    static final String TOKEN="org.dotabyss.player.cache";
    static final int CATALOG=1, LIST=2, OPEN=3;
    static final String[] PACKAGES={"jp.co.fanzagames.dotabyss_x_a.patcher","jp.co.fanzagames.dotabyss_x_a"};
    private final Map<Integer,Map<String,File>> sources=new HashMap<>();

    static File catalog(File base) {
        File[] files=new File(base,"com.unity.addressables").listFiles();
        File latest=null;
        if(files!=null) for(File p:files)
            if(p.getName().matches("-?\\d+\\.bin") && (latest==null || p.lastModified()>latest.lastModified())) latest=p;
        return latest;
    }
    static void list(File base, Map<String,File> files) {
        File[] dirs=new File(base,"UnityCache/Shared").listFiles();
        if(dirs==null)return;
        for(File dir:dirs) {
            File[] versions=dir.listFiles();
            if(versions!=null) for(File version:versions) {
                String hash=version.getName();
                if(hash.matches("[a-f0-9]{32}"))files.put(hash,new File(version,"__data"));
            }
        }
    }
    @Override protected synchronized boolean onTransact(int code, Parcel in, Parcel out, int flags) throws RemoteException {
        if(code==16777115){System.exit(0);return true;}
        if(code<CATALOG || code>OPEN)return super.onTransact(code,in,out,flags);
        in.enforceInterface(TOKEN);
        int which=in.readInt();
        if(which<0 || which>=PACKAGES.length)throw new SecurityException();
        File base=new File("/sdcard/Android/data/"+PACKAGES[which]+"/files");
        try {
            Map<String,File> index=sources.computeIfAbsent(which,k->new TreeMap<>());
            if(code==LIST) {
                int start=in.readInt();
                if(start==0){index.clear();list(base,index);}
                List<String> keys=new ArrayList<>(index.keySet());
                out.writeNoException();
                out.writeStringList(keys.subList(start,Math.min(start+512,keys.size())));
                return true;
            }
            File file=code==CATALOG?catalog(base):index.get(in.readString());
            if(file==null || !file.isFile()){out.writeNoException();out.writeInt(0);return true;}
            if(!file.getCanonicalPath().startsWith(base.getCanonicalPath()+"/"))throw new SecurityException();
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)) {
                out.writeNoException();out.writeInt(1);fd.writeToParcel(out,0);
            }
        } catch(IOException e){throw new IllegalStateException(e);}
        return true;
    }
    static Parcel call(IBinder binder,int op,int which,int start,String hash) throws IOException {
        Parcel a=Parcel.obtain(),b=Parcel.obtain();
        try {
            a.writeInterfaceToken(TOKEN);a.writeInt(which);
            if(op==LIST)a.writeInt(start);
            if(op==OPEN)a.writeString(hash);
            if(!binder.transact(op,a,b,0))throw new RemoteException();
            b.readException();return b;
        } catch(Exception e){b.recycle();throw new IOException("读取服务断开",e);}
        finally {a.recycle();}
    }
    static InputStream open(IBinder binder,int which,String hash) throws IOException {
        Parcel p=call(binder,hash==null?CATALOG:OPEN,which,0,hash);
        try {
            return p.readInt()==0?null:new ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.CREATOR.createFromParcel(p));
        } finally{p.recycle();}
    }
    static Set<String> hashes(IBinder binder,int which) throws IOException {
        Set<String> hashes=new HashSet<>();
        int start=0;
        while(true){
            Parcel p=call(binder,LIST,which,start,null);
            try {
                List<String> page=p.createStringArrayList();
                hashes.addAll(page); start+=page.size();
                if(page.size()<512)return hashes;
            }finally{p.recycle();}
        }
    }
}
