"""Sprawdza historię zmian dla Google Play i wypisuje „Informacje o wersji”.
Użycie: python3 play/notes.py [wersja]. Źródło: app/src/play/assets/changelog.txt (każda linia: polski ¦ angielski)."""
import pathlib, re, sys

FILE = "app/src/play/assets/changelog.txt"
LIMIT = 500


def entries():
    out = []
    for raw in pathlib.Path(FILE).read_text(encoding="utf8").splitlines():
        line = raw.strip()
        if line.startswith("## "):
            ver, _, date = line[3:].partition(" · ")
            out.append({"ver": ver, "date": date, "lines": []})
        elif line and not line.startswith("#"):
            pl, sep, en = line.partition(" ¦ ")
            if not sep or not en.strip() or " ¦ " in en:
                sys.exit(f"::error::{FILE}: brak tłumaczenia w linii „{line}”")
            out[-1]["lines"].append((pl, ("- " if pl.startswith("- ") else "") + en))
    return out


def notes(ver):
    """[(język, tekst)] z pierwszego wpisu; musi to być wersja, którą budujemy."""
    all_ = entries()
    if not all_ or all_[0]["ver"] != ver:
        sys.exit(f"::error::{FILE}: na górze jest {all_[0]['ver'] if all_ else 'nic'}, a budujemy {ver}")
    names = [e["ver"] for e in all_]
    if len(set(names)) != len(names):
        sys.exit(f"::error::{FILE}: ta sama wersja wpisana dwa razy")
    for e in all_:
        if not re.fullmatch(r"\d{4}-\d\d-\d\d", e["date"]) or len(e["lines"]) < 2 or e["lines"][0][0].startswith("- "):
            sys.exit(f"::error::{FILE}: wersja {e['ver']} potrzebuje daty, tytułu i punktów")
    out = []
    for i, lang in enumerate(("pl-PL", "en-US")):
        text = "\n".join(l[i] for l in all_[0]["lines"])
        if len(text) > LIMIT:
            sys.exit(f"::error::{FILE}: opis {lang} ma {len(text)} znaków, Google Play przyjmuje {LIMIT}")
        out.append((lang, text))
    return out


if __name__ == "__main__":
    v = sys.argv[1] if len(sys.argv) > 1 else entries()[0]["ver"]
    print("\n".join(f"<{lang}>\n{text}\n</{lang}>" for lang, text in notes(v)))
