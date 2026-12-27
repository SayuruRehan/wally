package io.github.sayururehan.wally.core

/** To support another bank, extend [TextBank] and add it here. Order doesn't matter: no two share a sender. */
object Banks {
    val all: List<BankParser> = listOf(
        ComBankParser, BocParser, PeoplesBankParser, HnbParser, SeylanParser, AmanaParser,
        SampathParser, DfccParser, NdbParser, NtbParser, PanAsiaParser,
        // Their wording isn't known yet, so their messages wait in Review.
        UnknownFormatBank("NSB", "NSB", listOf("NSB%"), setOf("NSB", "NSBSMS", "NSBBANK")),
        UnknownFormatBank("HSBC", "HSBC", listOf("HSBC%"), setOf("HSBC", "HSBCLK", "HSBCSL")),
        UnknownFormatBank("Standard Chartered", "SCB", listOf("StanChart%", "SCB%"), setOf("STANCHART", "SCB", "SCBSMS")),
        UnknownFormatBank("Cargills Bank", "Cargills Bank", listOf("Cargills%B%"), setOf("CARGILLSBNK", "CARGILLSBANK")),
        UnknownFormatBank("CDB", "CDB", listOf("CDB%"), setOf("CDB", "CDBSMS")),
        UnknownFormatBank("Union Bank", "Union Bank", listOf("Union%B%", "UBSMS%"), setOf("UNIONBANK", "UBSMS")),
    )

    fun forSender(sender: String): BankParser? = all.firstOrNull { it.handles(sender) }

    /** "Commercial Bank" is too long for a list row. */
    fun shortName(bankName: String): String = all.firstOrNull { it.bankName == bankName }?.shortName ?: bankName
}

private class UnknownFormatBank(name: String, short: String, like: List<String>, senders: Set<String>) :
    TextBank(name, short, Support.REVIEW_ONLY, like, senders) {
    override fun read(text: String): ParsedTxn? = null
}

/** Bank of Ceylon. BOCONLINE isn't listed, as it only sends one-time codes. */
object BocParser : TextBank("Bank of Ceylon", "BOC", Support.TESTED, listOf("BOC%"), setOf("BOC")) {
    // ATM Withdrawal Rs 4,000.00 From A/C No XXXXXXXXXX123. Balance available Rs 16,126.29 - Thank you for banking with BOC
    // Cash Cheque Debit CHQ/NO 123456 Rs 18,000.00 From A/C No XXXXXXXXXX123. Balance ...
    private val moved = rx("""^(?<what>[A-Z/ ]{4,40}?)(?<cheque> CHQ/NO \S+)? $AMOUNT (?<dir>From|To) A/C No\.? [X*]*(?<acc>\d{3,6})\. Balance available""")

    override fun read(text: String): ParsedTxn? = moved.find(text)?.let { m ->
        val what = m.opt("what")!!
        fun says(word: String) = what.contains(word, true)
        // The message says it twice: "Debit ... From" or "Credit ... To". If they disagree, let the user look.
        if (m.opt("dir").equals("to", true)) when {
            says("debit") || says("withdrawal") -> null
            says("cheque") -> m.txn(TxnType.CREDIT, "Cheque deposit")
            says("deposit") -> m.txn(TxnType.CREDIT, "Cash deposit")
            else -> m.txn(TxnType.CREDIT, "Money in")
        } else when {
            says("credit") || says("deposit") -> null
            m.opt("cheque") != null || says("cheque") -> m.txn(TxnType.TRANSFER_OUT, Merchants.CHEQUE)
            says("POS") -> m.txn(TxnType.PURCHASE, Merchants.CARD_PURCHASE)
            says("withdrawal") -> m.txn(TxnType.WITHDRAWAL, "ATM")
            says("transfer") -> m.txn(TxnType.TRANSFER_OUT, Merchants.ONLINE_TRANSFER)
            else -> m.txn(TxnType.PURCHASE, what)
        }
    }
}

/**
 * People's Bank. A payment from the app brings two messages: a debit with the account and the fee
 * included, and a confirmation with the payee. [Matching] joins them.
 */
object PeoplesBankParser : TextBank("People's Bank", "People's", Support.TESTED, listOf("Peoples%"), setOf("PEOPLESBANK", "PEOPLESCARD")) {
    // Dear Sir/Madam, Your A/C 280-2001****68 has been debited by Rs. 190.00 (POS @20:30 13/04/2026 at SOME SHOP).[Av_Bal: ...]
    private val moved = rx(
        """^Dear Sir/Madam, Your A/C \(?[\d-]*\*+(?<acc>\d{2,4})\)? has been (?<dir>debited|credited)(?<back> ?\(Reversal\))? by $AMOUNT ?""" +
            """\((?<what>[^@)]+?) ?@(?<time>\d{1,2}:\d{2}) (?<date>\d{1,2}/\d{1,2}/\d{2,4})(?: at (?<who>[^)]+))?\)""",
    )
    // Fund transfer Successful. LKR 5,000.00 to SOMEONE Account ****1234 on 2026-03-30 18:12:09. Call 1961
    private val confirmed = rx(
        """^(?<what>Mobile Payment|Fund transfer|Bill Payment|QR Payment) Successful[.,] $AMOUNT to (?:Merchant )?(?<who>.+?)""" +
            """(?: Ref No \S+| Account \S+)? on (?<date>\d{4}-\d{1,2}-\d{1,2}) (?<time>\d{1,2}:\d{2}(?::\d{2})?)""",
    )
    // Peoples Card X-X-X-1234 trxn LKR 3,450.00 @ SOME SHOP. [Av.Bal: ...]
    private val card = rx("""^Peoples Card [X*-]*(?<acc>\d{4}) trxn $AMOUNT @ ?(?<who>.+?) ?\.(?: |\[|$)""")

    override fun read(text: String): ParsedTxn? {
        moved.find(text)?.let { m ->
            val what = m.opt("what")!!
            val place = m.opt("who")
            fun says(vararg words: String) = words.any { what.contains(it, true) }
            return if (m.opt("dir").equals("credited", true)) when {
                m.opt("back") != null -> m.txn(TxnType.REFUND, place ?: "Refund")
                says("CDM", "cash") -> m.txn(TxnType.CREDIT, "Cash deposit")
                else -> m.txn(TxnType.CREDIT, "Money in")
            } else when {
                says("POS") -> m.txn(TxnType.PURCHASE, place ?: Merchants.CARD_PURCHASE)
                says("ATM") -> m.txn(TxnType.WITHDRAWAL, place ?: "ATM")
                says("LPAY", "PeoPAY", "Just Pay", "Tfr", "transfer") -> m.txn(TxnType.TRANSFER_OUT, Merchants.ONLINE_TRANSFER)
                says("charge", "fee") -> m.txn(TxnType.PURCHASE, Merchants.BANK_CHARGES)
                else -> m.txn(TxnType.PURCHASE, place ?: what)
            }
        }
        confirmed.find(text)?.let { m ->
            return m.txn(if (m.opt("what").equals("Fund transfer", true)) TxnType.TRANSFER_OUT else TxnType.PURCHASE, m.opt("who")!!)
        }
        return card.find(text)?.let { it.txn(TxnType.PURCHASE, it.opt("who")!!) }
    }
}

/** Hatton National Bank. */
object HnbParser : TextBank("Hatton National Bank", "HNB", Support.TESTED, listOf("HNB%"), setOf("HNB")) {
    private const val ACC = """[\dX*]*?[X*](?<acc>\d{2,4})\b"""
    private const val DOT_DATE = """Date: ?(?<date>\d{1,2}\.\d{1,2}\.\d{2,4}),? ?Time: ?(?<time>\d{1,2}:\d{2})"""

    // LKR 10,025.00 debited to Ac No:01902XXXXX33 on 04/09/25 17:20:15 Reason:MB:Someone Bal:LKR 6,597.54 ...
    private val moved = rx(
        """^$AMOUNT (?<dir>debited|credited) to Ac No: ?$ACC on (?<date>\d{1,2}/\d{1,2}/\d{2,4}) (?<time>\d{1,2}:\d{2}(?::\d{2})?) Reason: ?(?<who>.+?) ?Bal:""",
    )
    // A Transaction for LKR 25.00 has been debit ed to Ac No:01902XXXXX33 on 05/09/25 05:31:18 . Remarks :HNB Alert Charges.Bal: ...
    private val charge = rx(
        """^A Transaction for $AMOUNT has been (?<dir>debit|credit) ?ed to Ac No: ?$ACC on (?<date>\d{1,2}/\d{1,2}/\d{2,4}) (?<time>\d{1,2}:\d{2}(?::\d{2})?)""" +
            """(?: ?\. ?Remarks ?: ?(?<who>.+?)\. ?Bal:)?""",
    )
    // HNB SMS ALERT:INTERNET, Account:0190***4833,Location:SOME SHOP, US,Amount(Approx.):53.42 USD,Av.Bal:... LKR,Date:05.09.25,Time:11:51, ...
    private val card = rx("""^HNB SMS ALERT: ?[A-Z ]+, ?(?:Debit )?account: ?$ACC, ?Location: ?(?<who>.+?), ?[A-Z]{2}, ?Amount\(Approx\.\): ?$AMOUNT_FIRST.*?$DOT_DATE""")
    // HNB SMS ALERT:Transaction for Amt(Approx.): 560.00 LKR declined due to insufficient funds. ... Account: 0190***5845,Location: SOME SHOP, LK, ...
    private val declined = rx("""^HNB SMS ALERT: ?Transaction for Amt\(Approx\.\): ?$AMOUNT_FIRST declined.*?Account: ?$ACC, ?Location: ?(?<who>.+?), ?[A-Z]{2},.*?$DOT_DATE""")
    // TRANSACTION REVERSAL, Credit account:0190***5845,Location:SOME SHOP, LK,Amount:110.00 LKR,...
    private val reversal = rx("""^TRANSACTION REVERSAL, ?Credit account: ?$ACC, ?Location: ?(?<who>.+?), ?[A-Z]{2}, ?Amount: ?$AMOUNT_FIRST.*?$DOT_DATE""")
    // HNB ATM Withdrawal e-Receipt Amt(Approx.): 15000.00 LKR A/C: 0190***4833 Txn Fee: 30.00LKR Location: SOME BANK , LKA Term ID: ...
    private val atm = rx("""^HNB ATM Withdrawal e-Receipt Amt\(Approx\.\): ?$AMOUNT_FIRST A/C: ?$ACC Txn Fee: ?(?<fee>[\d,]*\.\d{2}) ?LKR Location: ?(?<who>.+?) ?, ?LKA?\b.*?$DOT_DATE""")
    // HNB Credit Card **1234 :SOME SHOP (Apprx) LKR 3,450.00 (14-Sep-2026 06:42:10 PM) Av.Bal : ...
    private val creditCard = rx(
        """\*\*(?<acc>\d{4}) ?: ?(?<who>.+?) ?\(Apprx\) ?$AMOUNT ?\((?<date>\d{1,2}-[A-Z]{3}-\d{4}) (?<time>\d{1,2}:\d{2}:\d{2} [AP]M)\)""",
    )

    // Sent to the person being paid. Their own bank reports the money separately.
    private val paymentNotice = rx("""^You received $AMOUNT from """)
    override fun skip(text: String) = paymentNotice.containsMatchIn(text)

    private val transferTag = rx("""^(?:MB|IB|CEFTS?|SLIPS?)\s*[:-]\s*""")
    private val chargeWords = rx("""charge|\bfees?\b|markup|commission""")

    override fun read(text: String): ParsedTxn? {
        moved.find(text)?.let { m ->
            val reason = m.opt("who")!!
            val name = reason.replace(transferTag, "")
            if (m.opt("dir").equals("credited", true)) {
                return m.txn(TxnType.CREDIT, if (rx("""\bInt\.? ?Pd""").containsMatchIn(reason)) "Interest" else if (name != reason) name else "Money in")
            }
            return when {
                rx("""\bATM\b""").containsMatchIn(reason) -> m.txn(TxnType.WITHDRAWAL, "ATM")
                chargeWords.containsMatchIn(reason) -> m.txn(TxnType.PURCHASE, Merchants.BANK_CHARGES)
                else -> m.txn(TxnType.TRANSFER_OUT, name.ifBlank { Merchants.ONLINE_TRANSFER })
            }
        }
        charge.find(text)?.let { m ->
            val about = m.opt("who")
            val name = if (about == null || chargeWords.containsMatchIn(about)) Merchants.BANK_CHARGES else about
            return m.txn(if (m.opt("dir").equals("credit", true)) TxnType.REFUND else TxnType.PURCHASE, name)
        }
        declined.find(text)?.let { return it.txn(TxnType.DECLINED, it.opt("who")!!) }
        card.find(text)?.let { return it.txn(TxnType.PURCHASE, it.opt("who")!!) }
        reversal.find(text)?.let { return it.txn(TxnType.REFUND, it.opt("who")!!) }
        atm.find(text)?.let { return it.txn(TxnType.WITHDRAWAL, it.opt("who")!!, fee = it.opt("fee")) }
        return creditCard.find(text)?.let { it.txn(TxnType.PURCHASE, it.opt("who")!!) }
    }
}

/** Seylan Bank. */
object SeylanParser : TextBank("Seylan Bank", "Seylan", Support.TESTED, listOf("SEYLAN%"), setOf("SEYLAN", "SEYLANBANK")) {
    // Seylan Card ...3687 debit Txn 9566324039 of LKR 5,000.00 done on 19/12/2025 04:18:36 PM at SOME SHOP KURUNEGALA LK. Avl bal 2,505.03
    private val card = rx(
        """^Seylan Card \.*(?<acc>\d{3,4}) (?<dir>debit|credit) Txn \S+ of $AMOUNT done on (?<date>\d{1,2}/\d{1,2}/\d{2,4}) (?<time>\d{1,2}:\d{2}(?::\d{2})? ?(?:[AP]M)?) at (?<who>.+?)\. ?Avl bal""",
    )
    // Cash machines show up as a bank, a machine code or a Seylan branch ("BR").
    private val machine = rx("""\b(?:people'?s bank|commercial bank|sampath bank|HNB|BOC|NTB|NDB|DFCC|ICBS|offsite|ATM|CRM ?\d*|BR)\b""")

    override fun read(text: String): ParsedTxn? = card.find(text)?.let { m ->
        val who = m.opt("who")!!
        when {
            m.opt("dir").equals("credit", true) -> m.txn(TxnType.REFUND, who)
            rx("""\bfees?\b|\bcharges?\b""").containsMatchIn(who) -> m.txn(TxnType.PURCHASE, Merchants.BANK_CHARGES)
            machine.containsMatchIn(who) -> m.txn(TxnType.WITHDRAWAL, who)
            else -> m.txn(TxnType.PURCHASE, who)
        }
    }
}

/** Amana Bank. */
object AmanaParser : TextBank("Amana Bank", "Amana", Support.TESTED, listOf("AMANA%"), setOf("AMANABANK", "AMANA")) {
    private const val ACC = """[*X]*(?<acc>\d{3,4})\b"""
    // POS trx of LKR 1,647.70 at SOME SHOP authorised from your A/C ***0001. Avail. Bal. ...
    private val pos = rx("""^POS trx of $AMOUNT at (?<who>.+?) authori[sz]ed from your A/C $ACC""")
    // Inward CEFTS trf of LKR 2,000.00 (REASON) from: SOMEONE credited to your A/C ***0001. ...
    private val inward = rx("""^Inward \S+ trf of $AMOUNT(?: \([^)]*\))? from: ?(?<who>.+?) credited to your A/C $ACC""")
    // IB CEFTS trf of LKR 4,800.00 & charge of LKR 25.00 (REASON) to: SOMEONE debited from your A/C ***0001. ...
    private val outward = rx("""^IB \S+ trf of $AMOUNT(?: & charge of LKR ?(?<fee>[\d,]*\.\d{2}))?(?: \([^)]*\))? to: ?(?<who>.+?) debited from your A/C $ACC""")
    // Profit of your Savings A/C ***0001 has been distributed to A/C ***0001. Profit Amount (Subject to Withholding Tax)LKR 11.57. ...
    private val profit = rx("""^Profit of your .*?A/C $ACC has been distributed .*?Profit Amount.*?\)? ?$AMOUNT""")

    override fun read(text: String): ParsedTxn? {
        pos.find(text)?.let { return it.txn(TxnType.PURCHASE, it.opt("who")!!) }
        outward.find(text)?.let { return it.txn(TxnType.TRANSFER_OUT, it.opt("who")!!, fee = it.opt("fee")) }
        inward.find(text)?.let { return it.txn(TxnType.CREDIT, "Money in") }
        return profit.find(text)?.txn(TxnType.CREDIT, "Interest")
    }
}

/** "Cr Crd no..**1234 Auth Pmt LKR 1,250.00 at SOME SHOP on SEP-14 Avl Bal ...", used by Sampath and Pan Asia. */
private val sharedCreditCard = rx("""^Cr Crd no\.* ?\*+(?<acc>\d{4}) Auth Pmt $AMOUNT at (?<who>.+?)(?: on [A-Z]{3}-\d{1,2}\b| Avl Bal\b|\.?$)""")

/** Sampath Bank. */
object SampathParser : TextBank("Sampath Bank", "Sampath", Support.EXPECTED, listOf("SAMP%"), setOf("SAMPCCTXN", "SAMPATHTXN", "SAMPATH", "SAMPATHBANK")) {
    // LKR 2,500.00 debited from AC **1234 at SOME SHOP 123456 on 14/09/2026 18:42:10 Avl Bal ...
    // LKR 5,000.00 debited from AC **1234 for SOMEONE -123456 on 14/09/2026 10:15:00
    private val moved = rx(
        """^$AMOUNT (?<dir>debited|credited) (?:from|to) AC \*+(?<acc>\d{2,6})(?<atm> via ATM)?(?: (?<how>at|for) (?<who>.+?))?""" +
            """(?: -?\d{5,}\b)?(?: on (?<date>\d{1,2}/\d{1,2}/\d{4}) (?<time>\d{1,2}:\d{2}(?::\d{2})?))?(?: Avl Bal\b.*|\.?)$""",
    )

    override fun read(text: String): ParsedTxn? {
        sharedCreditCard.find(text)?.let { return it.txn(TxnType.PURCHASE, it.opt("who")!!) }
        return moved.find(text)?.let { m ->
            val who = m.opt("who")
            when {
                m.opt("dir").equals("credited", true) -> m.txn(TxnType.CREDIT, who ?: "Money in")
                m.opt("atm") != null -> m.txn(TxnType.WITHDRAWAL, who ?: "ATM")
                m.opt("how").equals("at", true) -> m.txn(TxnType.PURCHASE, who!!)
                else -> m.txn(TxnType.TRANSFER_OUT, who ?: Merchants.ONLINE_TRANSFER)
            }
        }
    }
}

/** Pan Asia Bank. */
object PanAsiaParser : TextBank("Pan Asia Bank", "Pan Asia", Support.EXPECTED, listOf("PanAsia%", "Pan Asia%"), setOf("PANASIABANK", "PANASIA")) {
    override fun read(text: String): ParsedTxn? = sharedCreditCard.find(text)?.let { it.txn(TxnType.PURCHASE, it.opt("who")!!) }
}

/** DFCC Bank. */
object DfccParser : TextBank("DFCC Bank", "DFCC", Support.EXPECTED, listOf("DFCC%"), setOf("DFCCINFO", "DFCCALERTS", "DFCC", "DFCCBANK")) {
    // DEBITED LKR 3,450.00 ON (14/Sep/2026 18:42) CARD: SOME SHOP CARD**4521 AVBAL ...
    private val card = rx("""^(?<dir>DEBITED|CREDITED) $AMOUNT ON ?\((?<date>\d{1,2}/[A-Z]{3}/\d{4}) (?<time>\d{1,2}:\d{2})\) CARD: ?(?<who>.+?) CARD\*+(?<acc>\d{4})""")
    // Your A/C No: ****1234 has been debited with LKR3,450.00 on 14 Sep 2026 ref: POS SOME SHOP. Available bal ...
    private val account = rx("""^Your A/C No: ?\*+(?<acc>\d{3,6}) has been (?<dir>debited|credited) with $AMOUNT(?: on \d{1,2} [A-Z]{3} \d{4})?(?: ref: ?(?<who>.+?)\.(?: |$))?""")

    override fun read(text: String): ParsedTxn? {
        card.find(text)?.let { m ->
            return m.txn(if (m.opt("dir").equals("credited", true)) TxnType.REFUND else TxnType.PURCHASE, m.opt("who")!!)
        }
        return account.find(text)?.let { m ->
            val ref = m.opt("who").orEmpty()
            when {
                m.opt("dir").equals("credited", true) -> m.txn(TxnType.CREDIT, ref.ifBlank { "Money in" })
                rx("""^POS\b""").containsMatchIn(ref) -> m.txn(TxnType.PURCHASE, ref.drop(3).ifBlank { Merchants.CARD_PURCHASE })
                rx("""\bATM\b""").containsMatchIn(ref) -> m.txn(TxnType.WITHDRAWAL, "ATM")
                else -> m.txn(TxnType.TRANSFER_OUT, ref.replace(rx("""^CEFTS?\b\W*"""), "").ifBlank { Merchants.ONLINE_TRANSFER })
            }
        }
    }
}

/** National Development Bank. */
object NdbParser : TextBank("NDB Bank", "NDB", Support.EXPECTED, listOf("NDB%"), setOf("NDBCARD", "NDBALERTS", "NDB", "NDBBANK")) {
    // Card 4512****7788 Debited LKR 3,450.00 SOME SHOP 123456 2026-09-14 18:42:10 Avl Bal 120,550.00
    private val card = rx(
        """^(?:Your )?Card \d*[*X]+(?<acc>\d{4}) (?<dir>Debited|Credited) $AMOUNT (?<who>.+?)(?: \d{5,})? (?<date>\d{4}-\d{2}-\d{2}) (?<time>\d{2}:\d{2}(?::\d{2})?)""",
    )
    override fun read(text: String): ParsedTxn? = card.find(text)?.let { m ->
        m.txn(if (m.opt("dir").equals("credited", true)) TxnType.REFUND else TxnType.PURCHASE, m.opt("who")!!)
    }
}

/** Nations Trust Bank. */
object NtbParser : TextBank("Nations Trust Bank", "NTB", Support.EXPECTED, listOf("Nations%", "NTB%"), setOf("NATIONSSMS", "NTB", "NTBSMS")) {
    // Transaction approved on your Card 4512****7788 for LKR 3,450.00 at SOME SHOP Available Bal: ...
    private val card = rx("""\bCard (?:Ending )?[\d*X]*(?<acc>\d{4}) for $AMOUNT at (?<who>.+?) (?<end>Available Bal|(?:was |has been )?declined)""")
    // Other Bank Transfer (CEFTS) was performed from account ...1234 for LKR 5,000.00 to SOMEONE
    private val transfer = rx("""\bTransfer(?: \(CEFTS\))? was performed from (?:account|a/c) ?[.*X-]*(?<acc>\d{4}) for $AMOUNT(?: to (?<who>.+?))?\.?$""")

    override fun read(text: String): ParsedTxn? {
        card.find(text)?.let { m ->
            return m.txn(if (m.opt("end")!!.endsWith("declined", true)) TxnType.DECLINED else TxnType.PURCHASE, m.opt("who")!!)
        }
        return transfer.find(text)?.let { it.txn(TxnType.TRANSFER_OUT, it.opt("who") ?: Merchants.ONLINE_TRANSFER) }
    }
}
