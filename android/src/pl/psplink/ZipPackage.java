package pl.psplink;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Validate ZIP on the phone and stream a bounded, uncompressed tree to PSP. */
public final class ZipPackage {
    public static final long LIMIT = 128L * 1024 * 1024;
    public static final int ENTRIES = 2048;
    private static String key(String s) { return s.toLowerCase(Locale.US); }
    public static boolean validPath(String path) {
        if (path.length() == 0 || path.length() > 192) return false;
        String[] parts = path.split("/", -1);
        if (parts.length > 16) return false;
        for (String p : parts) {
            if (p.length() == 0 || p.length() > 64 || p.equals(".") || p.equals("..") ||
                p.endsWith(".") || p.endsWith(" ")) return false;
            for (int i=0; i<p.length(); i++) {
                char c=p.charAt(i);
                if (c<32 || c>126 || "\\:*?\"<>|".indexOf(c)>=0) return false;
            }
        }
        return !path.equalsIgnoreCase("PSPLINK.TMP");
    }
    private static void fail(String message) throws IOException { throw new IOException(message); }
    private static void copyRaw(InputStream source, File file) throws IOException {
        try (OutputStream out=new FileOutputStream(file)) {
            byte[] b=new byte[16384]; long total=0;
            for(int n;(n=source.read(b))!=-1;) {
                if(Thread.currentThread().isInterrupted()) fail("Anulowano.");
                total+=n; if(total>LIMIT) fail("ZIP przekracza 128 MiB.");
                out.write(b,0,n);
            }
        }
    }
    /** Returns true for ZIP packages, false for a standalone PBP. */
    public static boolean prepare(InputStream source, File output) throws IOException {
        File input=File.createTempFile("psplink-source-", ".tmp", output.getParentFile());
        try {
            copyRaw(source,input);
            byte[] magic=new byte[4];
            try(DataInputStream in=new DataInputStream(new FileInputStream(input))) { in.readFully(magic); }
            if(magic[0]==0 && magic[1]=='P' && magic[2]=='B' && magic[3]=='P') {
                try(InputStream in=new FileInputStream(input)) { AppPackage.copy(in,output); }
                return false;
            }
            pack(input,output);
            return true;
        } catch(IOException e) { output.delete(); throw e; }
        finally { input.delete(); }
    }
    private static void addParents(TreeMap<String,ZipEntry> tree, String path) throws IOException {
        int slash=path.lastIndexOf('/');
        if(slash<0) return;
        String parent=path.substring(0,slash);
        if(tree.containsKey(parent)) {
            ZipEntry e=tree.get(parent);
            if(e!=null && !e.isDirectory()) fail("Plik koliduje z folderem: "+parent);
        } else { addParents(tree,parent); tree.put(parent,null); }
    }
    public static String prepareSave(InputStream source, File output) throws IOException {
        File input=File.createTempFile("psplink-save-", ".zip", output.getParentFile());
        try { copyRaw(source,input); return pack(input,output,true); }
        catch(IOException e) { output.delete(); throw e; }
        finally { input.delete(); }
    }
    public static void pack(File input, File output) throws IOException { pack(input,output,false); }
    private static String pack(File input, File output, boolean save) throws IOException {
        String marker=save?"PARAM.SFO":"EBOOT.PBP";
        String folder="";
        try(ZipFile zip=new ZipFile(input)) {
            ArrayList<ZipEntry> entries=new ArrayList<>();
            HashSet<String> seen=new HashSet<>();
            String base=null; int boots=0;
            Enumeration<? extends ZipEntry> it=zip.entries();
            while(it.hasMoreElements()) {
                ZipEntry e=it.nextElement();
                if(entries.size()>=ENTRIES) fail("ZIP ma za wiele pozycji (maks. 2048).");
                String p=e.getName();
                if(e.isDirectory()) p=p.substring(0,p.length()-1);
                if(!validPath(p) || !seen.add(key(p))) fail("Niepoprawna lub powtórzona ścieżka ZIP: "+p);
                if(e.getMethod()!=ZipEntry.STORED && e.getMethod()!=ZipEntry.DEFLATED)
                    fail("Nieobsługiwana metoda kompresji ZIP.");
                if(e.getSize()<0 || e.getSize()>AppPackage.LIMIT || (e.isDirectory() && e.getSize()!=0))
                    fail("Plik w ZIP przekracza 32 MiB lub ma błędny rozmiar.");
                if(!e.isDirectory() && (p.equalsIgnoreCase(marker) || key(p).endsWith("/"+key(marker)))) {
                    boots++; int slash=p.lastIndexOf('/'); base=slash<0?"":p.substring(0,slash+1);
                }
                entries.add(e);
            }
            if(boots!=1) fail("ZIP musi zawierać dokładnie jeden "+marker+".");
            if(save) {
                if(base.isEmpty()) fail("Spakuj oryginalny folder save’a, a nie same pliki. PARAM.SFO musi być w folderze.");
                String root=base.substring(0,base.length()-1);
                folder=root.substring(root.lastIndexOf('/')+1);
                if(!AppPackage.validFolder(folder)) fail("Nieobsługiwana nazwa folderu save’a.");
            }
            TreeMap<String,ZipEntry> tree=new TreeMap<>();
            for(ZipEntry e:entries) {
                String p=e.getName();
                if(!p.startsWith(base)) continue; // packaging documentation outside the app
                p=p.substring(base.length());
                if(e.isDirectory() && p.endsWith("/")) p=p.substring(0,p.length()-1);
                if(p.length()==0) continue;
                if(p.equalsIgnoreCase(marker)) p=marker;
                if(!validPath(p)) fail("Niepoprawna ścieżka aplikacji.");
                addParents(tree,p);
                if(tree.containsKey(p) && tree.get(p)!=null) fail("Powtórzona ścieżka.");
                if(tree.containsKey(p) && !e.isDirectory()) fail("Plik koliduje z folderem.");
                tree.put(p,e);
            }
            if(tree.size()>ENTRIES) fail("Za wiele plików i folderów (maks. 2048).");
            seen.clear(); long total=12;
            for(Map.Entry<String,ZipEntry> item:tree.entrySet()) {
                if(!seen.add(key(item.getKey()))) fail("Nazwy różnią się tylko wielkością liter.");
                ZipEntry e=item.getValue();
                total+=11+item.getKey().length()+(e==null?0:e.getSize());
                if(total>LIMIT) fail("Aplikacja po rozpakowaniu przekracza 128 MiB.");
            }
            try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(output)))) {
                out.writeBytes("PLPK0001"); out.writeInt(tree.size());
                byte[] buffer=new byte[16384];
                for(Map.Entry<String,ZipEntry> item:tree.entrySet()) {
                    String path=item.getKey(); ZipEntry e=item.getValue();
                    boolean dir=e==null || e.isDirectory();
                    out.writeByte(dir?1:0); out.writeShort(path.length()); out.writeBytes(path);
                    out.writeInt(dir?0:(int)e.getSize()); out.writeInt(dir?0:(int)e.getCrc());
                    if(dir) continue;
                    CRC32 crc=new CRC32(); long count=0;
                    byte[] header=new byte[40]; int headerCount=0;
                    try(InputStream in=zip.getInputStream(e)) {
                        for(int n;(n=in.read(buffer))!=-1;) {
                            if(Thread.currentThread().isInterrupted()) fail("Anulowano.");
                            count+=n;
                            if(count>e.getSize() || count>AppPackage.LIMIT) fail("Błędny rozmiar pliku ZIP.");
                            int take=Math.min(n,40-headerCount);
                            System.arraycopy(buffer,0,header,headerCount,take); headerCount+=take;
                            crc.update(buffer,0,n); out.write(buffer,0,n);
                        }
                    }
                    if(count!=e.getSize() || crc.getValue()!=e.getCrc()) fail("Uszkodzony ZIP (CRC lub rozmiar).");
                    if(path.equals(marker)) {
                        if(save) {
                            if(count<20 || header[0]!=0 || header[1]!='P' || header[2]!='S' || header[3]!='F')
                                fail("Niepoprawny nagłówek PARAM.SFO.");
                        } else AppPackage.validate(header,count);
                    }
                }
            }
            return folder;
        } catch(IOException e) { output.delete(); throw e; }
    }
}
