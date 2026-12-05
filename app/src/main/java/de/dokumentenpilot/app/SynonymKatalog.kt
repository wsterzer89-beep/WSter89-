package de.dokumentenpilot.app

/**
 * Fachlich äquivalente Dokumentbezeichnungen. Keine allgemeine Levenshtein-
 * oder Teilstring-Suche: insbesondere Bescheide, Auskünfte und Anforderungen
 * dürfen nicht mit den eigentlichen Nachweisen verwechselt werden.
 *
 * Für neue Begriffe nur die entsprechende fachliche Familie erweitern.
 * Die Anzeigenamen bleiben mit bestehenden Mappen/Checklisten kompatibel.
 */
object SynonymKatalog {
    val familien: Map<String, Set<String>> = linkedMapOf(
        "Gehaltsabrechnungen" to setOf(
            "gehaltsabrechnung", "gehaltsabrechnungen", "lohnabrechnung",
            "lohnabrechnungen", "verdienstabrechnung", "verdienstabrechnungen",
            "bezügeabrechnung", "bezügeabrechnungen", "bezügemitteilung", "bezügemitteilungen",
            "lohn- und gehaltsabrechnung", "brutto-netto-abrechnung", "brutto netto abrechnung", "entgeltabrechnung",
            "entgeltabrechnungen", "entgeltnachweis", "entgeltnachweise",
            "gehaltsnachweis", "gehaltsnachweise", "verdienstnachweis",
            "verdienstnachweise", "lohnnachweis", "lohnnachweise", "lohnzettel", "gehaltszettel", "monatlicher verdienstnachweis", "abrechnung nach § 108 gewo",
            "abrechnung der brutto-netto-bezüge", "payroll",
            "entgeltbescheinigung", "entgeltbescheinigungen",
            "payslip", "payslips", "salary slip", "salary statement"
        ,
            "bulletin de salaire",
            "nómina",
            "pasek wynagrodzenia",
            "расчётный листок",
            "maaş bordrosu",
            "розрахунковий лист",
            "قسيمة الراتب"),
        "Kontoauszüge" to setOf(
            "kontoauszug", "kontoauszüge", "kontoauszügen",
            "bankauszug", "bankauszüge", "bankauszügen", "kontoumsatzübersicht", "kontoauszugsübersicht",
            "bank statement", "bank statements"
        ),
        "Personalausweis" to setOf("personalausweis", "ausweiskopie", "identitätsnachweis", "identity card",
            "carte d'identité",
            "documento nacional de identidad",
            "dowód osobisty",
            "удостоверение личности",
            "kimlik kartı",
            "посвідчення особи",
            "بطاقة الهوية"),
        "Arbeitsvertrag" to setOf("arbeitsvertrag", "arbeitsverträge", "anstellungsvertrag",
            "anstellungsverträge", "beschäftigungsvertrag", "beschäftigungsverträge", "employment contract"),
        "Mietvertrag" to setOf("mietvertrag", "mietverträge", "mietvereinbarung",
            "mietvereinbarungen", "wohnungsmietvertrag", "rental agreement", "tenancy agreement"),
        "Steuererklärung" to setOf("steuererklärung", "steuererklärungen", "einkommensteuererklärung",
            "einkommensteuererklärungen", "tax return",
            "déclaration fiscale",
            "declaración de impuestos",
            "zeznanie podatkowe",
            "налоговая декларация",
            "vergi beyannamesi",
            "податкова декларація",
            "الإقرار الضريبي"),
        "Steuerbescheid" to setOf("steuerbescheid", "steuerbescheide",
            "einkommensteuerbescheid", "einkommensteuerbescheide", "bescheid über einkommensteuer",
            "bescheid über die einkommensteuer", "bescheid für einkommensteuer", "tax assessment",
            "avis d'imposition",
            "liquidación tributaria",
            "decyzja podatkowa",
            "решение налогового органа",
            "vergi tahakkuk fişi",
            "податкове повідомлення-рішення",
            "إشعار التقييم الضريبي"),
        "Selbstauskunft" to setOf("selbstauskunft", "selbst auskunft",
            "personal financial disclosure",
            "déclaration de situation financière personnelle",
            "declaración de situación financiera personal",
            "oświadczenie o sytuacji finansowej",
            "анкета о финансовом положении",
            "kişisel mali durum beyanı",
            "анкета про фінансовий стан",
            "إقرار الوضع المالي الشخصي"),
        "Lohnsteuerbescheinigung" to setOf("lohnsteuerbescheinigung", "jahreslohnsteuerbescheinigung",
            "elektronische lohnsteuerbescheinigung",
            "annual wage tax certificate",
            "attestation annuelle de retenue fiscale sur salaire",
            "certificado anual de retenciones salariales",
            "roczne zaświadczenie o podatku od wynagrodzenia",
            "годовая справка об удержанном налоге с зарплаты",
            "yıllık ücret vergisi belgesi",
            "річна довідка про утриманий податок із зарплати",
            "شهادة ضريبة الأجور السنوية"),
        "Renteninformation" to setOf("renteninformation", "renteninformationen", "renten information", "renten informationen",
            "renten-info", "rentenmitteilung", "pension forecast statement",
            "relevé prévisionnel de retraite",
            "informe de previsión de pensión",
            "informacja o prognozowanej emeryturze",
            "информация о прогнозируемой пенсии",
            "tahmini emeklilik aylığı bildirimi",
            "інформація про прогнозовану пенсію",
            "بيان المعاش التقاعدي المتوقع"),
        "Rentenauskunft" to setOf("rentenauskunft", "rentenauskuenfte", "renten auskunft", "renten auskuenfte",
            "pension entitlement statement"),
        "Rentenbescheid" to setOf("rentenbescheid", "rentenbescheide",
            "rentenbewilligungsbescheid", "rentenanpassungsbescheid", "rentenfeststellungsbescheid", "pension award notice",
            "décision de pension",
            "resolución de pensión",
            "decyzja emerytalna",
            "решение о назначении пенсии",
            "emekli aylığı bağlama kararı",
            "рішення про призначення пенсії",
            "قرار المعاش"),
        "Rentenversicherungsverlauf" to setOf("rentenversicherungsverlauf", "versicherungsverlauf",
            "rentenversicherungsverläufe"),
        "Eigenkapitalnachweis" to setOf("eigenkapitalnachweis",
            "eigenkapitalnachweise", "nachweis des vorhandenen eigenkapitals",
            "proof of equity funds",
            "justificatif d'apport personnel",
            "justificante de fondos propios",
            "potwierdzenie wkładu własnego",
            "подтверждение собственных средств",
            "öz kaynak belgesi",
            "підтвердження власних коштів",
            "إثبات الأموال الذاتية"),
        "Einkommensnachweis" to setOf("einkommensnachweis", "einkommensnachweise", "einkommensbeleg", "proof of income"),
        "Zahlungsnachweis" to setOf("zahlungsnachweis", "zahlungsbeleg", "überweisungsbestätigung", "proof of payment"),
        "Quittung" to setOf("quittung", "quittungen", "kassenbeleg", "receipt"),
        "Sozialleistungsbescheid" to setOf("sozialleistungsbescheid", "bürgergeldbescheid", "wohngeldbescheid", "benefit notice"),
        "Schulbescheinigung" to setOf("schulbescheinigung", "schulbesuchsbescheinigung", "school attendance certificate"),
        "Ausbildungsnachweis" to setOf("ausbildungsnachweis", "ausbildungsbescheinigung", "training certificate"),
        "Medizinischer Befund" to setOf("medizinischer befund", "arztbrief", "befundbericht", "medical report"),
        "Behördliches Schreiben" to setOf("behördliches schreiben", "amtliches schreiben", "official letter"),
        "Kindergeldbescheid" to setOf("kindergeldbescheid", "kindergeldbescheide"),
        "Kreditvertrag" to setOf("kreditvertrag", "kreditverträge",
            "darlehensvertrag", "darlehensverträge", "loan agreement", "verbraucherdarlehensvertrag",
            "ratenkreditvertrag", "immobilienfinanzierungsvertrag", "baufinanzierungsvertrag",
            "finanzierungsvertrag", "kreditvereinbarung", "darlehensvereinbarung", "kreditunterlagen", "darlehensunterlagen",
            "contrat de prêt",
            "contrato de préstamo",
            "umowa kredytowa",
            "кредитный договор",
            "kredi sözleşmesi",
            "кредитний договір",
            "عقد قرض"),
        "Bausparvertrag" to setOf("bausparvertrag", "bausparverträge"),
        "Wohnflächenberechnung" to setOf("wohnflächenberechnung", "wohnflächenberechnungen",
            "living area calculation",
            "calcul de la surface habitable",
            "cálculo de superficie habitable",
            "obliczenie powierzchni mieszkalnej",
            "расчёт жилой площади",
            "yaşam alanı hesaplaması",
            "розрахунок житлової площі",
            "حساب المساحة السكنية"),
        "Grundbuchauszug" to setOf("grundbuchauszug", "grundbuchauszüge", "auszug aus dem grundbuch", "grundbuchabschrift",
            "land register extract",
            "extrait du registre foncier",
            "extracto del registro de la propiedad",
            "odpis z księgi wieczystej",
            "выписка из земельного реестра",
            "tapu sicil kaydı örneği",
            "витяг із земельного реєстру",
            "مستخرج السجل العقاري"),
        "Meldebescheinigung" to setOf("meldebescheinigung", "meldebescheinigungen",
            "meldebestätigung", "meldebestätigungen",
            "einwohnermeldebescheinigung", "wohnsitzbescheinigung", "certificate of residence",
            "attestation de résidence",
            "certificado de empadronamiento",
            "zaświadczenie o zameldowaniu",
            "справка о регистрации по месту жительства",
            "ikametgah belgesi",
            "довідка про місце проживання",
            "شهادة الإقامة"),
        "Geburtsurkunde" to setOf("geburtsurkunde", "geburtsurkunden", "birth certificate",
            "geburtsbescheinigung",
            "acte de naissance",
            "certificado de nacimiento",
            "akt urodzenia",
            "свидетельство о рождении",
            "doğum belgesi",
            "свідоцтво про народження",
            "شهادة الميلاد"),
        "Krankenversicherungsnachweis" to setOf("krankenversicherungsnachweis",
            "krankenversicherungsbescheinigung", "versicherungsnachweis krankenversicherung", "private krankenversicherung",
            "proof of health insurance",
            "attestation d'assurance maladie",
            "certificado de seguro médico",
            "potwierdzenie ubezpieczenia zdrowotnego",
            "подтверждение медицинского страхования",
            "sağlık sigortası belgesi",
            "підтвердження медичного страхування",
            "إثبات التأمين الصحي"),
        "Versicherungspolice" to setOf("versicherungspolice", "versicherungspolicen",
            "versicherungsschein", "versicherungsscheine", "versicherungsunterlagen",
            "insurance policy", "police d’assurance", "póliza de seguro", "polisa ubezpieczeniowa",
            "страховой полис", "sigorta poliçesi", "страховий поліс", "وثيقة تأمين"),
        "Versicherungsvertrag" to setOf("versicherungsvertrag", "versicherungsverträge", "insurance contract",
            "contrat d’assurance", "contrato de seguro", "umowa ubezpieczenia",
            "договор страхования", "sigorta sözleşmesi", "договір страхування", "عقد تأمين"),
        "Arbeitszeugnis" to setOf("arbeitszeugnis", "arbeitszeugnisse", "arbeitsreferenz"),
        "Nebenkostenabrechnung" to setOf("nebenkostenabrechnung", "nebenkostenabrechnungen",
            "betriebskostenabrechnung", "betriebskostenabrechnungen",
            "heizkostenabrechnung", "mietnebenkostenabrechnung", "service charge statement",
            "décompte des charges locatives",
            "liquidación de gastos de alquiler",
            "rozliczenie kosztów eksploatacyjnych",
            "расчёт эксплуатационных расходов",
            "yan gider hesap dökümü",
            "розрахунок експлуатаційних витрат",
            "كشف المصاريف الإضافية"),
        "Wohnungsgeberbestätigung" to setOf("wohnungsgeberbestätigung", "wohnungsgeberbestätigungen"),
        "Rechnung" to setOf("rechnung", "rechnungen", "invoice", "invoices"),
        "Aufenthaltstitel" to setOf("aufenthaltstitel", "aufenthaltserlaubnis"),
        "Führungszeugnis" to setOf("führungszeugnis", "polizeiliches führungszeugnis"),
        "Fahrzeugschein" to setOf("fahrzeugschein", "zulassungsbescheinigung teil i"),
        "Fahrzeugbrief" to setOf("fahrzeugbrief", "zulassungsbescheinigung teil ii"),
        "Führerschein" to setOf("führerschein", "fahrerlaubnis", "driving licence"),
        "Arztbrief" to setOf("arztbrief", "arztbriefe", "ärztlicher bericht"),
        "Laborbefund" to setOf("laborbefund", "laborbefunde", "laborbericht"),
        "Arbeitsunfähigkeitsbescheinigung" to setOf("arbeitsunfähigkeitsbescheinigung",
            "arbeitsunfähigkeitsbescheinigungen", "krankmeldung", "au bescheinigung"),
        "Darlehensvermittlungsauftrag" to setOf("darlehensvermittlungsauftrag", "kreditvermittlungsauftrag",
            "loan brokerage mandate",
            "mandat de courtage en crédit",
            "mandato de intermediación de crédito",
            "zlecenie pośrednictwa kredytowego",
            "поручение на кредитное посредничество",
            "kredi aracılık yetkisi",
            "доручення на кредитне посередництво",
            "تفويض الوساطة في القرض"),
        "Datenschutzbestätigung" to setOf("datenschutzbestätigung", "bestätigung zum datenschutz und unterlagenerhalt",
            "data protection acknowledgement",
            "confirmation de protection des données",
            "confirmación de protección de datos",
            "potwierdzenie ochrony danych",
            "подтверждение защиты данных",
            "veri koruma onayı",
            "підтвердження захисту даних",
            "إقرار حماية البيانات"),
        "Steuer-Identifikationsnummer" to setOf("steuer-identifikationsnummer", "steueridentifikationsnummer", "steuer-id", "tax identification number", "steuer – identifikationsnummer", "steuer identifikationsnummer",
            "numéro d'identification fiscale",
            "número de identificación fiscal",
            "numer identyfikacji podatkowej",
            "идентификационный номер налогоплательщика",
            "vergi kimlik numarası",
            "податковий номер",
            "رقم التعريف الضريبي"),
        "Jahresabschluss" to setOf("jahresabschluss", "jahresabschlüsse", "annual financial statements",
            "comptes annuels",
            "cuentas anuales",
            "roczne sprawozdanie finansowe",
            "годовая финансовая отчётность",
            "yıllık mali tablolar",
            "річна фінансова звітність",
            "القوائم المالية السنوية"),
        "Betriebswirtschaftliche Auswertung" to setOf("betriebswirtschaftliche auswertung", "bwa",
            "management accounts",
            "situation comptable intermédiaire",
            "informe contable de gestión",
            "bieżąca analiza finansowa",
            "текущий управленческий финансовый отчёт",
            "ara dönem mali değerlendirme",
            "поточний управлінський фінансовий звіт",
            "تقرير مالي إداري مرحلي"),
        "Summen- und Saldenliste" to setOf("summen- und saldenliste", "summen- und saldenlisten",
            "trial balance",
            "balance générale des comptes",
            "balance de sumas y saldos",
            "zestawienie obrotów i sald",
            "оборотно-сальдовая ведомость",
            "mizan",
            "оборотно-сальдова відомість",
            "ميزان المراجعة"),
        "Vermögensübersicht" to setOf("vermögensübersicht", "vermögensaufstellung",
            "statement of assets",
            "état du patrimoine",
            "estado patrimonial",
            "zestawienie majątku",
            "сведения об имуществе",
            "varlık dökümü",
            "відомості про майно",
            "بيان الأصول"),
        "Saldenbestätigung" to setOf("saldenbestätigung", "restschuldbestätigung",
            "balance confirmation",
            "attestation de solde",
            "certificado de saldo",
            "potwierdzenie salda",
            "подтверждение остатка",
            "bakiye teyit belgesi",
            "підтвердження залишку",
            "شهادة تأكيد الرصيد"),
        "Unterhaltsnachweis" to setOf("unterhaltsnachweis", "nachweise zu unterhaltsverpflichtungen", "nachweise zur unterhaltsberechtigung", "nachweise über unterhaltsverpflichtungen", "unterhaltsberechtigung",
            "proof of maintenance payments",
            "justificatif de pension alimentaire",
            "justificante de pensión alimenticia",
            "potwierdzenie alimentów",
            "подтверждение алиментных платежей",
            "nafaka belgesi",
            "підтвердження аліментних платежів",
            "إثبات النفقة"),
        "Lageplan" to setOf("lageplan", "flurkarte", "liegenschaftskarte", "auszug aus dem liegenschaftskataster",
            "site plan",
            "plan de situation",
            "plano de situación",
            "plan sytuacyjny",
            "ситуационный план",
            "vaziyet planı",
            "ситуаційний план",
            "مخطط الموقع"),
        "Kaufvertragsentwurf" to setOf("kaufvertragsentwurf", "entwurf des notariellen kaufvertrags", "entwurf notarieller kaufvertrag", "entwurf des notariellen kaufvertrages",
            "draft property purchase agreement",
            "projet d'acte de vente immobilière",
            "borrador de contrato de compraventa inmobiliaria",
            "projekt umowy sprzedaży nieruchomości",
            "проект договора купли-продажи недвижимости",
            "taşınmaz satış sözleşmesi taslağı",
            "проєкт договору купівлі-продажу нерухомості",
            "مسودة عقد بيع العقار"),
        "Notarieller Kaufvertrag" to setOf("notarieller kaufvertrag", "notariellen kaufvertrag",
            "notarized property purchase agreement",
            "acte notarié de vente immobilière",
            "escritura notarial de compraventa",
            "notarialna umowa sprzedaży nieruchomości",
            "нотариальный договор купли-продажи недвижимости",
            "noter onaylı taşınmaz satış sözleşmesi",
            "нотаріальний договір купівлі-продажу нерухомості",
            "عقد بيع عقار موثق"),
        "Gesamtkostenaufstellung" to setOf("gesamtkostenaufstellung", "baukostenaufstellung",
            "total cost breakdown",
            "décompte du coût total",
            "desglose de costes totales",
            "zestawienie kosztów całkowitych",
            "смета общих затрат",
            "toplam maliyet dökümü",
            "кошторис загальних витрат",
            "بيان التكاليف الإجمالية"),
        "Bauzeichnungen" to setOf("bauzeichnungen", "grundrisse", "gebäudeschnitte", "gebäudeansichten",
            "architectural drawings",
            "plans architecturaux",
            "planos arquitectónicos",
            "rysunki architektoniczne",
            "архитектурные чертежи",
            "mimari çizimler",
            "архітектурні креслення",
            "الرسومات المعمارية"),
        "Verbraucherbauvertrag" to setOf("verbraucherbauvertrag",
            "consumer construction contract",
            "contrat de construction avec un consommateur",
            "contrato de construcción con consumidor",
            "umowa budowlana z konsumentem",
            "договор строительства с потребителем",
            "tüketici inşaat sözleşmesi",
            "договір будівництва зі споживачем",
            "عقد بناء مع المستهلك"),
        "Feuerrohbauversicherung" to setOf("feuerrohbauversicherung",
            "construction fire insurance",
            "assurance incendie en cours de construction",
            "seguro de incendio durante la construcción",
            "ubezpieczenie budowy od pożaru",
            "страхование строящегося здания от пожара",
            "inşaat yangın sigortası",
            "страхування будівництва від пожежі",
            "تأمين الحريق أثناء البناء"),
        "Baugenehmigung" to setOf("baugenehmigung", "building permit",
            "permis de construire",
            "licencia de obras",
            "pozwolenie na budowę",
            "разрешение на строительство",
            "yapı ruhsatı",
            "дозвіл на будівництво",
            "رخصة البناء"),
        "Exposé" to setOf("exposé", "immobilienexposé", "exposee",
            "property sales brochure",
            "dossier de présentation immobilière",
            "folleto inmobiliario",
            "prospekt nieruchomości",
            "описание объекта недвижимости",
            "gayrimenkul tanıtım dosyası",
            "опис об'єкта нерухомості",
            "ملف عرض العقار"),
        "Objektfotos" to setOf("objektfotos", "innenaufnahmen", "außenaufnahmen",
            "property photographs",
            "photographies du bien immobilier",
            "fotografías del inmueble",
            "zdjęcia nieruchomości",
            "фотографии объекта недвижимости",
            "gayrimenkul fotoğrafları",
            "фотографії нерухомості",
            "صور العقار"),
        "Gebäudeversicherung" to setOf("gebäudeversicherung", "wohngebäudeversicherung",
            "building insurance",
            "assurance du bâtiment",
            "seguro del edificio",
            "ubezpieczenie budynku",
            "страхование здания",
            "bina sigortası",
            "страхування будівлі",
            "تأمين المبنى"),
        "Bürgergeldbescheid" to setOf("bürgergeldbescheid", "bürgergeld", "bürgegeld",
            "bürgergeldbewilligungsbescheid", "bürgergeldbescheide",
            "German citizen's benefit award notice",
            "notification d'attribution du Bürgergeld",
            "resolución de concesión del Bürgergeld",
            "decyzja o przyznaniu Bürgergeld",
            "решение о назначении Bürgergeld",
            "Bürgergeld yardım kararı",
            "рішення про призначення Bürgergeld",
            "قرار منح إعانة Bürgergeld"),
        "Grundrentenbescheid" to setOf("grundrentenbescheid", "grundrente", "grundrentenzuschlag",
            "bescheid über grundrentenzuschlag",
            "German basic pension supplement notice",
            "notification de majoration Grundrente",
            "resolución del complemento Grundrente",
            "decyzja o dodatku Grundrente",
            "решение о надбавке Grundrente",
            "Grundrente ek ödeme kararı",
            "рішення про доплату Grundrente",
            "قرار إضافة Grundrente"),
        "Energieausweis" to setOf("energieausweis", "energieausweise", "energiebedarfsausweis",
            "energieverbrauchsausweis", "bedarfsausweis", "verbrauchsausweis", "energy performance certificate",
            "diagnostic de performance énergétique",
            "certificado de eficiencia energética",
            "świadectwo charakterystyki energetycznej",
            "энергетический паспорт здания",
            "enerji kimlik belgesi",
            "енергетичний сертифікат будівлі",
            "شهادة كفاءة الطاقة"),
        "Stromrechnung" to setOf("stromrechnung", "stromabrechnung", "stromkostenabrechnung",
            "stromjahresabrechnung", "stromkostenrechnung", "elektrizitätsrechnung", "electricity bill",
            "facture d'électricité",
            "factura de electricidad",
            "rachunek za prąd",
            "счёт за электроэнергию",
            "elektrik faturası",
            "рахунок за електроенергію",
            "فاتورة الكهرباء")
    )

    private val ocrNull = Regex("""(?<=\p{L})0(?=\p{L})""")
    private val ocrEins = Regex("""(?<=\p{L})1(?=\p{L})""")
    private val ocrSilbentrennung = Regex("""(?<=\p{L})-\h*\R\s*(?=\p{L})""")
    private val ocrGetrennteAbrechnung = Regex("""(?<=\p{L})\s+\R\s*(?=abrechnung(?![\p{L}\p{N}]))""")
    private val ocrGetrennteKomposita = Regex("""(?<=\p{L})[ _-]+(?=(?:abrechnung(?:en)?|vereinbarung(?:en)?|vertraege?|vertraegen?|vertraege|vertrag|auszuege?|auszug|bescheide?|bescheid|nachweise?|nachweis)(?![\p{L}\p{N}]))""")
    private val komposita = Regex("""(?<=\p{L})[ _-]+(?=(?:abrechnung(?:en)?|vereinbarung(?:en)?|vertraege?|vertrag|auszuege?|auszug|bescheide?|bescheid|nachweise?|nachweis)(?![\p{L}\p{N}]))""")
    private val bindestriche = Regex("""[‐‑‒–—−]""")
    private val leerraum = Regex("""[\s\p{Zs}]+""")

    /** OCR-Zeilenumbrüche, Umlautvarianten und getrennte Komposita normalisieren. */
    fun normalisieren(text: String): String =
        text.lowercase(java.util.Locale.ROOT)
            .replace("\u00ad", "")
            .replace(bindestriche, "-")
            .replace('\u00a0', ' ').replace('\u202f', ' ')
            .replace(ocrNull, "o")
            .replace(ocrEins, "l")
            .replace(ocrSilbentrennung, "")
            .replace(ocrGetrennteAbrechnung, "")
            .replace(ocrGetrennteKomposita, "")
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
            .replace(komposita, "")
            .replace(leerraum, " ")
            .trim()

    private class Alias(val fixwort: String, val muster: Regex)

    private fun muster(begriff: String): Alias {
        val teile = normalisieren(begriff).split(' ').filter { it.isNotBlank() }
        val pattern = teile.joinToString("""[\s_-]+""") { Regex.escape(it) }
        return Alias(teile.maxBy { it.length }, Regex("""(?<![\p{L}\p{N}])$pattern(?![\p{L}\p{N}])"""))
    }

    private val musterNachArt: Map<String, List<Alias>> =
        familien.mapValues { (_, woerter) -> woerter.map(::muster) }

    private val kanonischeBegriffe = familien.flatMap { (art, begriffe) ->
        (begriffe + art).map { normalisieren(it).replace(Regex("[_-]+"), " ") to art }
    }.toMap()

    fun kanonischeArt(bezeichnung: String): String? =
        kanonischeBegriffe[normalisieren(bezeichnung).replace(Regex("[_-]+"), " ")]

    fun passt(art: String, text: String): Boolean {
        return passtNormalisiert(art, normalisieren(text))
    }

    internal fun passtNormalisiert(art: String, normal: String): Boolean {
        val treffer = musterNachArt[art].orEmpty().any { it.fixwort in normal && it.muster.containsMatchIn(normal) }
        return treffer && (art != "Notarieller Kaufvertrag" || fundstellen(normal).any { it.first == art })
    }

    internal fun beginntMit(art: String, normal: String): Boolean =
        musterNachArt[art].orEmpty().any { it.fixwort in normal && it.muster.matchAt(normal, 0) != null }

    fun fundstellen(text: String): List<Pair<String, IntRange>> {
        val normal = normalisieren(text)
        val trefferListe = musterNachArt.flatMap { (art, muster) ->
            muster.asSequence().filter { it.fixwort in normal }.flatMap { alias ->
                alias.muster.findAll(normal).map { art to it.range }
            }.toList()
        }
        val entwuerfe = trefferListe.filter { it.first == "Kaufvertragsentwurf" }
        return trefferListe.filterNot { (art, bereich) ->
            art == "Notarieller Kaufvertrag" && entwuerfe.any {
                it.second.first <= bereich.last && bereich.first <= it.second.last
            }
        }.sortedWith(compareBy<Pair<String, IntRange>> { it.second.first }
            .thenByDescending { it.second.last - it.second.first })
            .fold(mutableListOf<Pair<String, IntRange>>()) { result, treffer ->
                // Überlappende Synonyme derselben Art nicht doppelt zählen.
                if (result.none { it.first == treffer.first && it.second.first <= treffer.second.last && treffer.second.first <= it.second.last }) {
                    result.add(treffer)
                }
                result
            }
    }

    fun erkannteArten(text: String): List<String> = fundstellen(text).map { it.first }.distinct()

    fun synonyme(wort: String): Set<String> {
        val normal = normalisieren(wort)
        val familie = familien.entries.firstOrNull { (_, begriffe) ->
            begriffe.any { normalisieren(it) == normal }
        } ?: return setOf(wort)
        return familie.value
    }
}
