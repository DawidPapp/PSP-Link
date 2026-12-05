# PSP Link

Przesyłanie plików między PSP i Androidem przez Wi-Fi oraz eksperymentalne pobieranie aktualizacji bezpośrednio z GitHub Releases.

**Sprzęt docelowy:** PSP-3004, OFW 6.20. Kompilacja i testy na komputerze nie zastępują testu HTTPS na konsoli.

## Instalacja i test aktualizacji

1. Pobierz `EBOOT.PBP` z [Releases](https://github.com/DawidPapp/PSP-Link/releases/latest).
2. Prześlij go działającym PSP Link do **nowego** folderu, np. `PSPLink050`, albo skopiuj przez USB do `PSP/GAME/PSPLink050/EBOOT.PBP`.
3. Uruchom nową wersję w **Gra → Memory Stick**.
4. Wybierz **Aktualizacje → Test HTTPS z GitHub**.

## Wgrywanie ISO (0.8.0)

Zaktualizuj PSP Link na PSP i Androidzie. W telefonie wybierz **Memory Stick → Wgraj ISO**, podaj nazwę bez rozszerzenia i wybierz **surowy plik `.iso`**. Zapis zostanie umieszczony w `ms0:/ISO/Nazwa.iso`. Uruchamianie gry wymaga aktywnego ARK/CFW; samo przesłanie nie umożliwi uruchamiania ISO w OFW. Ta opcja nie instaluje ani nie zmienia firmware.

- Limit: **2 GiB minus 2 KiB** (2147481600 bajtów). Nazwa: 1–40 liter ASCII, cyfr, `_` lub `-`; rozszerzenie `.iso` dodawane automatycznie. ZIP, CSO i obrazy UMD Video nie są celem tej funkcji.
- Telefon tworzy tymczasową kopię pliku, potrzebuje więc dodatkowego wolnego miejsca o rozmiarze ISO. Dane są przesyłane strumieniowo w małych buforach; cały obraz nie trafia do RAM-u.
- Po wysłaniu telefon pokazuje **Sprawdzanie ISO na PSP**. Poczekaj na końcowy sukces: PSP odczytuje cały plik i porównuje CRC32 z kopią na telefonie. Transfer przez PSP Wi-Fi może długo trwać. Sprawdzanie nagłówka ISO9660 i CRC służy wykrywaniu błędów; nie jest testem zgodności gry ani podpisem autora.
- Istniejące ISO nie są nadpisywane. Po błędzie nowy plik jest usuwany. Po wyłączeniu zasilania może zostać `ISO/.Nazwa.part` — usuń go przez USB lub użyj innej nazwy. Nie ma wznawiania transferu.
- Po sukcesie zamknij PSP Link i uruchom grę w **Gra → Memory Stick**, z aktywnym ARK/CFW. APK używa tego samego podpisu co 0.6.0 i 0.7.0.

Testy komputerowe obejmują syntetyczny obraz 64 MiB, CRC i pełny odczyt, granice rozmiaru, złe nagłówki, zerwanie połączenia, błąd zapisu, wadliwe rename oraz ochronę istniejących plików. Nie zastępują próby z grą na fizycznym PSP; pełny transfer obrazu bliskiego limitowi 2 GiB nie był testowany na konsoli.

## Wgrywanie save’ów (0.7.0)

Zaktualizuj EBOOT na PSP i APK na Androidzie. W telefonie wybierz **Memory Stick → Wgraj save → Wybierz ZIP**. APK używa tego samego klucza co 0.6.0, więc można je zaktualizować bez odinstalowania.

Spakuj **oryginalny folder zapisu**, np. `ULES00001DATA/PARAM.SFO`, `ULES00001DATA/DATA.BIN` i pozostałe pliki. Obsługiwana jest też struktura `PSP/SAVEDATA/ULES00001DATA/...`. Telefon automatycznie zachowa nazwę folderu i prześle go do `PSP/SAVEDATA/ULES00001DATA/`. Nie wybieraj opcji „Wgraj aplikację” dla save’ów.

W ZIP-ie musi być dokładnie jeden `PARAM.SFO` w folderze; paczka zawierająca same pliki na wierzchu albo kilka save’ów zostanie odrzucona. **Istniejące zapisy nie są nadpisywane** — ta wersja importuje tylko zapis, którego folderu jeszcze nie ma na PSP. Nie zmieniaj nazwy folderu, aby obejść ten warunek; gra może takiego zapisu nie rozpoznać.

Przesyłane są wszystkie pliki i podfoldery zapisu. Limity i sprawdzanie CRC są takie same jak dla paczek homebrew. `PARAM.SFO` otrzymuje docelową nazwę dopiero po odebraniu i sprawdzeniu wszystkich plików. Przerwane transfery są sprzątane; po utracie zasilania może być potrzebne usunięcie niepełnego folderu przez USB. Poprawny transfer i podstawowe sprawdzenie nagłówka SFO nie potwierdzają zgodności zapisu z grą.

## Instalowanie homebrew z ZIP (0.6.0)

Zainstaluj zarówno nowy EBOOT na PSP, jak i `PSP-Link.apk` na Androidzie. W telefonie wybierz **Memory Stick → Wgraj aplikację**, wpisz nazwę **nowego** folderu i wybierz plik PBP lub ZIP. Po komunikacie sukcesu zamknij PSP Link i uruchom aplikację w **Gra → Memory Stick**.

ZIP może zawierać `EBOOT.PBP` na wierzchu, `Nazwa/EBOOT.PBP` albo `PSP/GAME/Nazwa/EBOOT.PBP`. Telefon znajduje dokładnie jeden EBOOT i przesyła wszystkie pliki z jego folderu, zachowując podfoldery i puste katalogi. Materiały poza folderem aplikacji (np. README autora) nie są instalowane. Paczki z kilkoma aplikacjami trzeba rozdzielić. Pliki nie trafiają poza `PSP/GAME/Nazwa`; ZIP-y wymagające instalacji dodatkowych plików poza tym folderem nie są obsługiwane.

- ZIP: metody Store i Deflate; bez hasła. Maks. 128 MiB dla ZIP-a i pakietu po rozpakowaniu wraz z metadanymi, 32 MiB na plik i 2048 pozycji (łącznie z folderami).
- Ścieżki wewnętrzne: ASCII, do 192 znaków, do 64 na składnik, do 16 poziomów. Spacje wewnątrz nazw są obsługiwane. Nazwa folderu docelowego: 1–40 liter ASCII, cyfr, `_` lub `-`.
- ZIP jest sprawdzany na telefonie, a dane przesyłane strumieniowo. Telefon potrzebuje miejsca w pamięci podręcznej na ZIP oraz jego rozpakowaną zawartość.
- PSP sprawdza CRC32 i odczytuje każdy zapisany plik. `EBOOT.PBP` otrzymuje docelową nazwę dopiero po odebraniu całości. Istniejące foldery nie są nadpisywane.
- Po błędzie lub zerwaniu połączenia nowy folder jest usuwany. Po wyłączeniu zasilania może zostać niepełny folder — usuń go przez USB lub wybierz inną nazwę. Nie ma wznawiania transferów.
- Samo wgranie nie zmienia zgodności aplikacji z OFW/CFW. Poprawny nagłówek PBP i CRC nie są podpisem autora ani testem uruchomienia gry.

APK 0.6.0 jest podpisane nowym kluczem (poprzedni klucz nie był zapisany w repozytorium). Jeśli Android odrzuci aktualizację, odinstaluj starą aplikację i zainstaluj nową; zapisany adres połączenia będzie trzeba wpisać ponownie. Nie usuwa to plików z PSP. Wymagany Android 6.0 lub nowszy, tak jak w poprzednim APK.

## Repozytorium wbudowane

Fabryczne repozytorium: **DawidPapp/PSP-Link**. Wybierz **Aktualizacje → Sprawdź aktualizacje**; `repozytorium.txt` nie jest potrzebne. Aktualizator PSP pobiera tylko EBOOT; APK aktualizuj oddzielnie. Po aktualizacji PSP Link trzeba zamknąć starą wersję i uruchomić nową z menu konsoli.

## Funkcje

- Menu inspirowane wersją Androidową, dostosowane do ekranu 480×272.
- Systemowe okno wyboru zapisanej sieci Wi-Fi.
- Przesyłanie TXT do 1 MiB, pojedynczych PBP do 32 MiB oraz aplikacji z ZIP z dodatkowymi plikami.
- GitHub HTTPS z kontrolą certyfikatu i nazwy hosta; sprawdzanie rozmiaru, PBP i SHA-256 aktualizacji.
- Brak nadpisywania istniejących folderów aplikacji.

Suma SHA-256 pochodzi z opisu wydania pobranego przez HTTPS. Nie jest to osobny podpis autora. Użytkownik ufa właścicielowi skonfigurowanego repozytorium.

## Budowanie

PSPDEV **v20261101**, biblioteki curl i mbedTLS dostarczone z SDK. Na Debianie zainstaluj Python 3, Pillow oraz `fonts-open-sans`.

```sh
python3 psp/ui/build_assets.py
export PSPDEV=/pelna/sciezka/do/pspdev
export PATH="$PSPDEV/bin:$PATH"
make -C psp
python3 tools/make_release.py
```

`psp/ui/cacert.pem` zawiera publiczne certyfikaty CA z curl.se; nie zawiera kluczy prywatnych. Generator osadza je i czcionkę w EBOOT, aby nie wymagał dodatkowych plików.

Workflow buduje PSP, uruchamia testy (również Java ZIP → odbiornik PSP na komputerze) i publikuje `EBOOT.PBP`, `psplink-update.txt` oraz przygotowane wcześniej APK z `downloads/`. APK 0.8.0 zbudowano lokalnie z tych źródeł za pomocą Android SDK Platform 35 i Build Tools 35.0.0, Java 21. Przed kolejnym wydaniem zwiększ `CURRENT_VERSION` w `psp/update_format.h`. Opublikowane wersje nie są nadpisywane.

## Testy

```sh
python3 tests/test_protocol.py
python3 tests/test_wifi.py
cc -Wall -Wextra -Werror tests/test_update_format.c -o test-format
./test-format
python3 tests/test_install.py
```

Testy instalacji używają symulowanego pobierania i API PSP. Testy na fizycznym PSP pozostają konieczne.

Pełna instrukcja: [README.txt](README.txt). Licencje zależności: [licenses](licenses/).

## Budowanie Androida

Ustaw `ANDROID_PLATFORM` (folder zawierający android.jar) i `ANDROID_BUILD_TOOLS`, dodaj Java do PATH, a następnie uruchom `bash android/build.sh`. Skrypt wymaga prywatnego `android/test-key.jks`, alias `test`; klucza nie publikujemy. Można wskazać inny klucz przez `ANDROID_KEYSTORE`, `ANDROID_KEY_ALIAS`, `ANDROID_STORE_PASS` i `ANDROID_KEY_PASS` (argumenty hasła w formacie apksigner, np. `env:NAZWA_ZMIENNEJ`). Wynik: `android/PSP-Link-Test.apk`. Do aktualizacji istniejącego APK potrzebny jest ten sam klucz podpisu.
