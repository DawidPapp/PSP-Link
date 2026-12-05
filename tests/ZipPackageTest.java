import pl.psplink.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class ZipPackageTest {
    static File dir; static byte[] pbp;
    static File zip(String[] names, byte[][] data, boolean stored) throws Exception {
        File f=File.createTempFile("test-", ".zip",dir);
        try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(f))) {
            for(int i=0;i<names.length;i++) {
                ZipEntry e=new ZipEntry(names[i]);
                if(stored) {e.setMethod(ZipEntry.STORED);e.setSize(data[i].length);CRC32 crc=new CRC32();crc.update(data[i]);e.setCrc(crc.getValue());}
                out.putNextEntry(e);out.write(data[i]);out.closeEntry();
            }
        }
        return f;
    }
    static void reject(File source) throws Exception {
        File out=new File(dir,"bad.pkg");boolean failed=false;
        try { ZipPackage.pack(source,out); } catch(IOException expected) {failed=true;}
        if(!failed || out.exists()) throw new AssertionError("Accepted invalid ZIP: "+source);
    }
    static void rejectSave(File source) throws Exception {
        File out=new File(dir,"bad-save.pkg");boolean failed=false;
        try(InputStream in=new FileInputStream(source)) { ZipPackage.prepareSave(in,out); }
        catch(IOException expected) {failed=true;}
        if(!failed || out.exists()) throw new AssertionError("Accepted invalid save ZIP");
    }
    public static void main(String[] args) throws Exception {
        dir=new File(args[0]);pbp=Files.readAllBytes(Paths.get(args[1]));
        byte[] empty=new byte[0], data="hello assets".getBytes("US-ASCII");
        for(String base:new String[]{"", "Demo/", "PSP/GAME/Demo/"}) {
            for(boolean stored:new boolean[]{false,true}) {
                File z=zip(new String[]{base+"EBOOT.PBP",base+"data/music/theme.bin",base+"empty/",base+"zero.txt"},new byte[][]{pbp,data,empty,empty},stored);
                File out=new File(dir,"good.pkg");
                try(InputStream in=new FileInputStream(z)) {if(!ZipPackage.prepare(in,out))throw new AssertionError();}
            }
        }
        for(String name:new String[]{"../escape", "/absolute", "a\\b", "a:b", "a/../b", "a/./b", "a//b", "file. ","PSPLINK.TMP","zażółć"})
            reject(zip(new String[]{"EBOOT.PBP",name},new byte[][]{pbp,data},false));
        reject(zip(new String[]{"A/EBOOT.PBP","B/EBOOT.PBP"},new byte[][]{pbp,pbp},false));
        reject(zip(new String[]{"readme.txt"},new byte[][]{data},false));
        reject(zip(new String[]{"EBOOT.PBP","data/A","data/a"},new byte[][]{pbp,data,data},false));
        reject(zip(new String[]{"EBOOT.PBP","Data/a","data/b"},new byte[][]{pbp,data,data},false));
        reject(zip(new String[]{"EBOOT.PBP","data","data/a"},new byte[][]{pbp,data,data},false));
        reject(zip(new String[]{"EBOOT.PBP"},new byte[][]{data},false));
        byte[] huge=new byte[(int)AppPackage.LIMIT+1];
        reject(zip(new String[]{"EBOOT.PBP","huge.bin"},new byte[][]{pbp,huge},false));
        byte[] max=new byte[(int)AppPackage.LIMIT];
        reject(zip(new String[]{"EBOOT.PBP","a","b","c","d"},new byte[][]{pbp,max,max,max,max},false));
        String[] many=new String[2049];byte[][] values=new byte[many.length][];
        for(int i=0;i<many.length;i++){many[i]="x"+i;values[i]=empty;}many[0]="EBOOT.PBP";values[0]=pbp;
        reject(zip(many,values,false));
        File corrupt=zip(new String[]{"EBOOT.PBP","x.bin"},new byte[][]{pbp,data},true);
        byte[] bytes=Files.readAllBytes(corrupt.toPath());
        for(int i=0;i<bytes.length-data.length;i++) {
            if(bytes[i]=='h' && bytes[i+1]=='e' && bytes[i+2]=='l' && bytes[i+3]=='l') {bytes[i]='X';break;}
        }
        Files.write(corrupt.toPath(),bytes); reject(corrupt);
        File out=new File(dir,"raw.pbp");
        if(ZipPackage.prepare(new ByteArrayInputStream(pbp),out) || !Arrays.equals(pbp,Files.readAllBytes(out.toPath())))throw new AssertionError();
        byte[] sfo=new byte[20];sfo[1]='P';sfo[2]='S';sfo[3]='F';
        for(String base:new String[]{"ULES00001DATA/", "PSP/SAVEDATA/ULES00001DATA/"}) {
            File z=zip(new String[]{base+"PARAM.SFO",base+"DATA.BIN",base+"sub/",base+"sub/extra.bin"},
                       new byte[][]{sfo,data,empty,data},false);
            try(InputStream in=new FileInputStream(z)) {
                if(!ZipPackage.prepareSave(in,new File(dir,"save.pkg")).equals("ULES00001DATA"))throw new AssertionError();
            }
        }
        rejectSave(zip(new String[]{"PARAM.SFO","DATA.BIN"},new byte[][]{sfo,data},false));
        rejectSave(zip(new String[]{"A/PARAM.SFO","B/PARAM.SFO"},new byte[][]{sfo,sfo},false));
        rejectSave(zip(new String[]{"A/DATA.BIN"},new byte[][]{data},false));
        rejectSave(zip(new String[]{"A/PARAM.SFO"},new byte[][]{data},false));
        rejectSave(zip(new String[]{"A/PARAM.SFO","A/../escape"},new byte[][]{sfo,data},false));
        rejectSave(zip(new String[]{"A/PARAM.SFO","A/PSPLINK.TMP"},new byte[][]{sfo,data},false));
        System.out.println("PASS: save ZIP root discovery, original folder name, PARAM.SFO header, missing/multiple saves, unsafe paths and cleanup.");
        System.out.println("PASS: ZIP root detection, stored/deflate, nested/empty directories, bounds, CRC, aliases, traversal, missing/multiple EBOOT, raw PBP regression.");
    }
}
