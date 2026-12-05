#define ISO_LIMIT 2147481600u
#ifndef ISO_DIR
#define ISO_DIR "ms0:/ISO/"
#endif

static bool iso_size(unsigned n) { return n>=18*2048 && n<=ISO_LIMIT && n%2048==0; }
static bool iso_name(const char *p)
{
    if (!*p || strlen(p)>40) return false;
    for (;*p;++p)
        if (!(*p>='a' && *p<='z') && !(*p>='A' && *p<='Z') &&
            !(*p>='0' && *p<='9') && *p!='_' && *p!='-') return false;
    return true;
}
static bool iso_primary(const unsigned char *b, unsigned offset, unsigned n)
{
    for (unsigned i=0;i+7<=n;i+=2048)
        if (offset+i>=32768 && offset+i<65536 && b[i]==1 &&
            !memcmp(b+i+1,"CD001",5) && b[i+6]==1) return true;
    return false;
}
static bool iso_verify(int fd, const char *path, unsigned size, uint32_t expected)
{
    SceIoStat st;
    if (sceIoGetstat(path,&st)<0 || !FIO_S_ISREG(st.st_mode) || st.st_size!=size) return false;
    SceUID f=sceIoOpen(path,PSP_O_RDONLY,0);
    if (f<0) return false;
    unsigned char b[32768]; unsigned done=0, notified=0;
    uint32_t crc=crc32(0L,Z_NULL,0);bool ok=true,primary=false;
    while (done<size && ok && running) {
        unsigned n=size-done<sizeof(b)?size-done:sizeof(b);
        if (sceIoRead(f,b,n)!=(int)n) {ok=false;break;}
        primary=primary || iso_primary(b,done,n);
        crc=crc32(crc,b,n);done+=n;
        if (done-notified>=4*1024*1024 || done==size) {
            char message[32];snprintf(message,sizeof(message),"CHECK %u\n",(unsigned)((uint64_t)done*100/size));
            ok=reply(fd,message);notified=done;
        }
    }
    if (sceIoClose(f)<0) ok=false;
    return ok && done==size && primary && crc==expected;
}
static void upload_iso(int fd, const char *name, unsigned size)
{
    char path[80],temp[80];SceIoStat st;
    snprintf(path,sizeof(path),ISO_DIR "%s.iso",name);
    snprintf(temp,sizeof(temp),ISO_DIR ".%s.part",name);
    sceIoMkdir(ISO_DIR,0777);
    if (sceIoGetstat(path,&st)>=0) {reply(fd,"ERR ISO juz istnieje. Nie nadpisano pliku\n");return;}
    if (sceIoGetstat(temp,&st)>=0) {reply(fd,"ERR Istnieje plik .part. Usun go przez USB lub wybierz inna nazwe\n");return;}
    SceUID f=sceIoOpen(temp,PSP_O_WRONLY|PSP_O_CREAT|PSP_O_EXCL,0666);
    if (f<0) {reply(fd,"ERR Nie mozna zapisac ISO na karcie\n");return;}
    unsigned char digest[4],b[32768];unsigned done=0;
    bool ok=reply(fd,"GO\n") && wire(fd,digest,4,false),primary=false,renamed=false;
    uint32_t expected=ok?package_u32(digest):0,crc=crc32(0L,Z_NULL,0);
    while (ok && done<size) {
        unsigned n=size-done<sizeof(b)?size-done:sizeof(b);
        if (!wire(fd,b,n,false)) {ok=false;break;}
        primary=primary || iso_primary(b,done,n);
        unsigned offset=0;
        while (offset<n) {
            int wrote=sceIoWrite(f,b+offset,n-offset);
            if (wrote<=0) break;
            offset+=wrote;
        }
        if (offset!=n) {ok=false;break;}
        crc=crc32(crc,b,n);done+=n;
    }
    if (sceIoClose(f)<0) ok=false;
    if (ok) ok=primary && crc==expected && sceIoGetstat(path,&st)<0;
    if (ok) {renamed=sceIoRename(temp,path)>=0;ok=renamed;}
    if (ok) ok=reply(fd,"CHECK 0\n") && iso_verify(fd,path,size,expected);
    if (!ok) {
        sceIoRemove(temp);
        if (renamed) sceIoRemove(path);
        reply(fd,"ERR Transfer ISO przerwany, brak miejsca lub blad weryfikacji\n");
    } else {++received;reply(fd,"OK\n");}
}
