/* PLPK0001: big-endian count; repeated type:u8, pathlen:u16, path,
   size:u32, CRC32:u32, bytes. ZIP parsing/decompression happens on Android. */
#define PACKAGE_LIMIT (128u * 1024u * 1024u)
#define PACKAGE_ENTRIES 2048u
#define PACKAGE_PATH 192

static uint32_t package_u32(const unsigned char *p)
{
    return (uint32_t)p[0]<<24 | (uint32_t)p[1]<<16 | (uint32_t)p[2]<<8 | p[3];
}
static bool package_read(int fd, void *p, unsigned n, unsigned *left)
{
    if (n > *left || !wire(fd,p,n,false)) return false;
    *left -= n;
    return true;
}
static bool package_path(const char *p)
{
    if (!*p || strlen(p)>PACKAGE_PATH || !strcasecmp(p,"PSPLINK.TMP")) return false;
    unsigned depth=0;
    do {
        const char *end=strchr(p,'/');
        size_t n=end?(size_t)(end-p):strlen(p);
        if (++depth>16 || !n || n>64 || p[n-1]=='.' || p[n-1]==' ') return false;
        for (size_t i=0;i<n;++i)
            if ((unsigned char)p[i]<32 || (unsigned char)p[i]>126 || strchr("\\:*?\"<>|",p[i])) return false;
        if (!end) break;
        p=end+1;
    } while (true);
    return true;
}
/* Only called on a folder created by this request. Bounded by validated paths. */
static bool package_remove(const char *path, unsigned depth)
{
    if (depth>16) return false;
    SceUID dir=sceIoDopen(path);
    if (dir<0) return false;
    bool ok=true; int result;
    SceIoDirent e;
    for (;;) {
        memset(&e,0,sizeof(e)); result=sceIoDread(dir,&e);
        if (result<=0) break;
        if (!strcmp(e.d_name,".") || !strcmp(e.d_name,"..")) continue;
        char child[320];
        if (snprintf(child,sizeof(child),"%s/%s",path,e.d_name)>=(int)sizeof(child)) { ok=false; break; }
        if (FIO_S_ISDIR(e.d_stat.st_mode)) { if (!package_remove(child,depth+1)) ok=false; }
        else if (sceIoRemove(child)<0) ok=false;
    }
    if (result<0) ok=false;
    if (sceIoDclose(dir)<0) ok=false;
    if (sceIoRmdir(path)<0) ok=false;
    return ok;
}
static bool package_check(const char *path, unsigned size, uint32_t expected, int marker)
{
    SceIoStat st;
    if (sceIoGetstat(path,&st)<0 || !FIO_S_ISREG(st.st_mode) || st.st_size!=size) return false;
    SceUID f=sceIoOpen(path,PSP_O_RDONLY,0);
    if (f<0) return false;
    unsigned left=size; unsigned char b[4096];
    uint32_t crc=crc32(0L,Z_NULL,0); bool ok=true,first=true;
    while (left && ok) {
        unsigned n=left<sizeof(b)?left:sizeof(b);
        int got=sceIoRead(f,b,n);
        if (got!=(int)n || (first && marker==1 && !pbp_header(b,size)) ||
            (first && marker==2 && (size<20 || memcmp(b,"\0PSF",4)))) { ok=false; break; }
        crc=crc32(crc,b,n); left-=n; first=false;
    }
    if (sceIoClose(f)<0) ok=false;
    return ok && crc==expected && (!marker || size>=(marker==2?20u:40u));
}
static void upload_package(int fd, const char *name, unsigned left, bool save)
{
    char root[64], path[320], temporary[256], bootpath[256];
    const char *marker=save?"PARAM.SFO":"EBOOT.PBP";
    if (save) sceIoMkdir(SAVEDATA,0777);
    snprintf(root,sizeof(root),"%s%s",save?SAVEDATA:GAME,name);
    snprintf(temporary,sizeof(temporary),"%s/PSPLINK.TMP",root);
    snprintf(bootpath,sizeof(bootpath),"%s/%s",root,marker);
    SceIoStat st;
    if (sceIoGetstat(root,&st)>=0) { reply(fd,save?"ERR Save juz istnieje. Zachowano oryginal, brak nadpisywania\n":"ERR Folder juz istnieje. Wybierz inna nazwe\n"); return; }
    /* Track names to reject case aliases even on hosts with case-sensitive disks. */
    char (*names)[PACKAGE_PATH+1]=calloc(PACKAGE_ENTRIES,sizeof(*names));
    unsigned char *types=calloc(PACKAGE_ENTRIES,1);
    if (!names || !types) { free(names); free(types); reply(fd,"ERR Brak pamieci\n"); return; }
    if (sceIoMkdir(root,0777)<0) { free(names);free(types);reply(fd,"ERR Nie mozna utworzyc folderu\n");return; }
    const char *error="ERR Pakiet przerwany, uszkodzony lub brak miejsca\n";
    bool ok=reply(fd,"GO\n"), have_boot=false;
    unsigned char header[12]; unsigned count=0, boot_size=0; uint32_t boot_crc=0;
    if (!ok || !package_read(fd,header,12,&left) || memcmp(header,"PLPK0001",8)) ok=false;
    else { count=package_u32(header+8); if (!count || count>PACKAGE_ENTRIES) ok=false; }
    for (unsigned i=0;ok && i<count;++i) {
        unsigned char h[8], small[3];
        if (!package_read(fd,small,3,&left)) { ok=false;break; }
        unsigned type=small[0], len=(unsigned)small[1]*256+small[2];
        if (type>1 || !len || len>PACKAGE_PATH || !package_read(fd,names[i],len,&left)) {ok=false;break;}
        names[i][len]=0; types[i]=type;
        if (strlen(names[i])!=len || !package_path(names[i]) || !package_read(fd,h,8,&left)) {ok=false;break;}
        unsigned size=package_u32(h); uint32_t crc=package_u32(h+4);
        if (size>APP_LIMIT || size>left || (type && (size || crc))) {ok=false;break;}
        bool parent_ok=strchr(names[i],'/')==NULL;
        const char *slash=strrchr(names[i],'/');
        for (unsigned j=0;j<i;++j) {
            if (!strcasecmp(names[i],names[j])) {ok=false;break;}
            if (slash && strlen(names[j])==(size_t)(slash-names[i]) &&
                !strncmp(names[i],names[j],slash-names[i]) && types[j]==1) parent_ok=true;
        }
        if (!ok || !parent_ok) {ok=false;break;}
        bool boot=!strcasecmp(names[i],marker);
        if (boot && (type || have_boot || size<(save?20u:40u))) {ok=false;break;}
        snprintf(path,sizeof(path),"%s/%s",root,names[i]);
        if (type) { if (sceIoMkdir(path,0777)<0) ok=false; continue; }
        const char *target=boot?temporary:path;
        if (sceIoGetstat(target,&st)>=0) {ok=false;break;}
        SceUID f=sceIoOpen(target,PSP_O_WRONLY|PSP_O_CREAT|PSP_O_TRUNC,0666);
        if (f<0) {ok=false;break;}
        unsigned remaining=size; unsigned char b[4096]; uint32_t sum=crc32(0L,Z_NULL,0);
        while (ok && remaining) {
            unsigned n=remaining<sizeof(b)?remaining:sizeof(b);
            if (!package_read(fd,b,n,&left)) {ok=false;break;}
            unsigned pos=0;
            while (pos<n) {
                int wrote=sceIoWrite(f,b+pos,n-pos);
                if (wrote<=0) break;
                pos+=wrote;
            }
            if (pos!=n) {ok=false;break;}
            sum=crc32(sum,b,n);remaining-=n;
        }
        if (sceIoClose(f)<0) ok=false;
        if (ok && (sum!=crc || !package_check(target,size,crc,boot?(save?2:1):0))) ok=false;
        if (ok && boot) {have_boot=true;boot_size=size;boot_crc=crc;}
    }
    if (ok && (!have_boot || left)) ok=false;
    /* Publish EBOOT / PARAM.SFO only after the entire tree has arrived and passed readback. */
    if (ok) ok=sceIoRename(temporary,bootpath)>=0 && package_check(bootpath,boot_size,boot_crc,save?2:1);
    if (!ok) {
        if (!package_remove(root,0)) error="ERR Instalacja nieudana. Usun niepelny folder przez USB\n";
        reply(fd,error);
    } else {++received;reply(fd,"OK\n");}
    free(names);free(types);
}
