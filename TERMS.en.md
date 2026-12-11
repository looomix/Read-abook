# Read abook — Terms of Use and Disclaimer

**Version 1.1** | **Effective: 11 December 2026** | 中文版（为准）: [`TERMS.md`](TERMS.md)

> These terms govern the use of Read abook (the "Software"). **By downloading, installing, running, copying or otherwise using the Software, you confirm that you have read, understood and accepted these terms in full.** If you do not accept them, stop using the Software and delete it together with all copies.
>
> These terms govern *your conduct* and the *allocation of responsibility* only. **They do not add restrictions to, or subtract from, the rights granted by the Apache License 2.0** (see §3.3).

---

## 1. Definitions

1.1 **"Software"** means the Read abook source code, build artifacts (Windows / Linux / macOS desktop, Android), documentation, examples and icon assets.
1.2 **"Maintainers"** means the organisers and code contributors of the GitHub repository `looomix/Read-abook`.
1.3 **"You"** means the natural person or entity that downloads, installs, runs or uses the Software.
1.4 **"Book source"** means any rule, address or configuration that you import yourself and that describes how to search for and retrieve book content from a third-party site.
1.5 **"Third-party service"** means any external endpoint that you configure and enable, including book-source sites, WebDAV servers, AI model APIs, speech-synthesis APIs, update feeds and OPDS clients.
1.6 **"Content"** means text, images, audio and other works obtained through a book source or an imported file.

## 2. Acceptance and scope

2.1 The Software is provided free of charge as open source, so consent cannot be obtained individually before use; **actual use therefore constitutes acceptance.** You may stop using and delete the Software at any time to end the application of these terms to you.

2.2 These terms apply however you obtained the Software, including GitHub Releases, your own builds, and third-party mirrors, forks or redistributions. **Redistributors must ship these terms (or equivalent terms) and bear sole responsibility for their distribution. The Maintainers accept no responsibility for any third-party installer, modified build or add-on.**

2.3 These terms do not govern your relationship with any third-party service provider, and do not replace that provider's terms of service or privacy policy.

## 3. Nature of the Software: a general-purpose tool, not a content service

3.1 The Software is a **general-purpose local reading interface and rule-evaluation tool**. Its functions are limited to format parsing, layout rendering, speech playback, local retrieval, annotation and multi-device sync. The book-source list is empty on first launch.

3.2 The Software **does not embed, supply, host, index, search, download or distribute** any book, book source, audiovisual work or other content; it does not operate a content service, content marketplace or online publishing service, and is not a provider of online publishing services or information-content services under applicable PRC regulations.

3.3 **Relationship to the open-source licence.** The code is licensed under the **Apache License 2.0**, which grants irrevocable rights to use, copy, modify, distribute and sublicense. **These terms neither narrow nor condition those rights**; they govern conduct and liability only. Where these terms conflict with the Apache License 2.0 as to use of the code, the licence prevails.

3.4 The Software **contains no feature** to break paywalls, circumvent digital rights management (DRM), evade geographic restrictions, forge subscription status or bulk-scrape restricted accounts, and provides no device, component or service intended for those purposes.

3.5 Whether to access a site, what to access and how often is determined solely by rules you import. The Maintainers do not preconfigure, recommend, endorse or maintain any book source pointing to a specific work, and will not publish book-source lists in the repository.

## 4. Book sources and content: your responsibility

4.1 The legality, authenticity, accuracy, completeness and safety of the book sources you import — and of all content obtained through them — rest with you and the relevant content provider.

4.2 You must hold the necessary rights or authorisation for any content you access, copy, store or play, and must comply with the target site's terms of service, `robots` policy and rate limits. The built-in per-domain rate limiting and back-off are **technical aids only**; they are not a compliance guarantee.

4.3 You must not obtain content by sharing another person's account, avoiding billing, impersonating an identity, or bypassing login or verification mechanisms.

4.4 Any claim, complaint, administrative penalty or criminal liability arising from your importing, accessing, copying, storing, playing or disseminating behaviour is yours alone. **The Software has no ability to review the legality of third-party content and assumes no duty to review or monitor it.**

## 5. Prohibited uses

By using the Software you undertake not to:

5.1 **Infringe copyright or neighbouring rights** — reproduce, distribute or communicate works without authorisation; remove or alter rights-management information; deliberately circumvent technological measures; disseminate infringing content at scale for profit (which may engage criminal liability under PRC law).

5.2 **Circumvent payment or licensing mechanisms** — crack subscriptions, break paywalls, evade DRM or geographic restrictions, or forge subscription status or entitlement credentials.

5.3 **Produce or disseminate unlawful or harmful content** — pornography, violence or terrorism, content endangering national security, content harmful to minors, or any other prohibited information.

5.4 **Commercial content distribution** — provide content services to the public without the qualifications required by law, including any licence required for online publishing services.

5.5 **Violate personal information or privacy** — scrape, aggregate, sell or unlawfully provide another person's personal information; process personal information without consent.

5.6 **Destructive use** — attack, stress-test, exploit vulnerabilities in, or deny service to any third-party site; use the Software for any purpose that violates mandatory law.

5.7 **Strip rights notices** — remove SPDX identifiers, copyright notices, `LICENSE` or `NOTICE` from the source, or imply official endorsement using the project name or icons without permission.

5.8 Breach of any of the above is a material breach of these terms. The Maintainers may accordingly withdraw your convenience of using the project name, icons and official distribution channels (without affecting the licence already granted to the code under Apache License 2.0).

## 6. Third-party services and interfaces

6.1 The Software may connect to third-party services that you configure. Those services are independent of this project; their availability, content, billing, privacy practices and legality are the provider's responsibility. The Software makes no warranty as to their continuity, accuracy or legality, and accepts no liability for loss caused by their change, interruption, charging, blocking, takedown or data breach.

6.2 **AI and online speech.** When you enable AI reading assistance, or point the speech engine at an online endpoint, relevant chapter excerpts, questions and text to be synthesised are sent through the endpoint you configured. AI output is generated by third-party models; it is **not warranted to be true, accurate, complete, lawful or non-infringing**, does not constitute medical, legal, financial, psychological or other professional advice, and must not be relied on for decisions.

6.3 **Non-public protocol endpoint.** The Edge speech engine relies on a third party's **undocumented protocol** and is enabled only if you supply your own credential via the environment variable `READABOOK_EDGE_TOKEN`; it is off by default and no vendor token is bundled. Such use may breach the provider's terms; the risk and consequences are yours, and use in commercial or production settings is not recommended.

6.4 **External program dependency.** Chapter-level audio tempo adjustment relies on an `ffmpeg` executable that you install yourself. This project **does not bundle or redistribute** it; its licensing and compliance are yours and the relevant provider's. Where it is absent, the feature is unavailable and the project bears no liability for that.

6.5 **Voice and personality rights.** Use of voice samples you import, custom voices and third-party TTS voices requires appropriate authorisation. A natural person's voice is protected under PRC civil law by reference to portrait rights. Synthesised speech must not impersonate any person, fabricate statements or mislead.

## 7. Data, privacy and personal information

7.1 **Local by default.** Reading records, book-source configuration, notes, bookmarks and statistics are stored by default only in the local data directory (desktop: `%USERPROFILE%\.readabook` or `~/.readabook`). As of version 1.0.0, and verified against the source tree and dependency manifests, the Software contains no account system, advertising component, third-party analytics or crash-reporting component, and sends no usage data to the Maintainers.

7.2 **Commitment to disclose changes.** If a future version introduces telemetry, crash reporting, remote configuration or accounts, this will be disclosed in this document and in release notes, and your express consent will be obtained before it is enabled.

7.3 **Inevitable network disclosure.** To perform operations you initiate, the Software sends requests to targets you specify (book-source sites, WebDAV, AI and speech endpoints, update feeds, LAN peers). Those targets can therefore observe your IP address, User-Agent, request time and requested path. Their handling of that information is governed by their own privacy policies; this project neither controls nor warrants it.

7.4 **Your compliance duties.** If you are a business or organisation, you must independently discharge notice, consent, data-minimisation and cross-border transfer duties in respect of personal information you process through the Software. Where you enable an overseas AI or speech service, responsibility for the cross-border transfer is yours.

7.5 **No data retention.** The project holds none of your reading data, so it has neither records nor capability to provide such data to authorities or third parties. You may erase all local data at any time by deleting the data directory (which also destroys your ability to decrypt stored credentials).

## 8. Limits of credential encryption (important)

8.1 **Mechanism.** WebDAV passwords, AI API keys and sync passphrases are encrypted with AES-256-GCM before being stored in the database; the key file `.vault` shares the data directory's lifetime.

8.2 **Limit.** Because key and ciphertext sit in the **same directory**, the mechanism **only reduces** exposure when a database file is copied, mis-sent or leaked in isolation. It **does not protect** against anyone with full read access to the data directory — including malware on the machine, other users of the same account, unencrypted system backups, auto-syncing cloud folders, and physical access to the device.

8.3 **Consequences.** Deleting or losing `.vault` permanently destroys decryption ability. A full backup zip contains the database and book assets but **not** `.vault`, so credentials must be re-entered after migrating or reinstalling.

8.4 **Advice.** Do not treat the Software as your only credential store. Use least-privilege, revocable, dedicated keys or sub-accounts. **If you cannot tolerate disclosure of a given credential, do not store it here.**

## 9. LAN sync, OPDS and updates

9.1 LAN pairing sync and the OPDS catalogue are served over **plain HTTP** on the local network, with a 6-digit pairing code. On paths that carry no access check (such as the OPDS catalogue and individual book bodies), other devices on the same network segment may be able to read your shelf and text.

9.2 Enable these services only on **trusted networks**. Do not enable them on public Wi-Fi, shared office networks, rented cloud hosts, or any address reachable from the internet. You bear the risk of interception, unauthorised access and disclosure; no transport-layer confidentiality is warranted.

9.3 The update mechanism reads the release-feed JSON you configure, downloads the installer and enforces SHA-256 and size checks. **A passing check only means the file matches what the feed declares — not that the installer is safe, free of malicious code, or published by the Maintainers.** If you point the feed at a third-party address, all consequences are yours.

9.4 On Windows and macOS the resulting install is handed to the system installer (equivalent to your running that installer yourself). Verify origin and integrity before installing.

## 10. No warranty

10.1 The Software is provided "as is" and "as available", without any express or implied warranty, including merchantability, fitness for a particular purpose, non-infringement, freedom from viruses, uninterrupted or error-free operation, and freedom from data loss.

10.2 In particular, the project **does not warrant**: that any book source is available, lawful or durable; the legality, accuracy or completeness of third-party content; the correctness of AI or speech output; fault-free operation across devices, OS versions or networks; or that a redistributed or modified build is free of malicious code.

10.3 The Software is **not intended for safety-critical or high-reliability use** (including medical care, transport, industrial control, financial trading and emergency response), and must not be used as a basis for decisions in those settings.

10.4 This section is consistent with **section 7 of the Apache License 2.0** and does not narrow it; where they conflict, the licence prevails.

10.5 Back up your important data (notes, annotations, book-source configuration) regularly and assess your own risk.

## 11. Limitation of liability

11.1 To the maximum extent permitted by law, the Maintainers and contributors are not liable for any indirect, incidental, special, punitive or consequential loss, including lost profits, loss or corruption of data, damage to equipment, business interruption, reputational harm, third-party claims and loss caused by third-party service outages.

11.2 Where such liability cannot be wholly excluded, the Maintainers' and contributors' **aggregate liability shall not exceed the amount you actually paid for the Software** — which is zero, the Software being free.

11.3 **Non-excludable liability.** Nothing in this section excludes or limits liability that cannot lawfully be excluded, including liability for property loss caused intentionally or by gross negligence, for personal injury, or otherwise under mandatory law.

11.4 This project is a **personal, non-commercial open-source project**: it charges nothing and offers no service-level commitment, technical support, fix deadline or data-recovery service. These terms do not create a consumer-merchant relationship, but they do not affect any liability that cannot lawfully be excluded.

## 12. Your responsibility and indemnity

12.1 You are solely responsible for your own conduct, including importing book sources, configuring third-party services, choosing what to access, and disseminating content you obtain.

12.2 If your breach of section 5 (prohibited uses), or your infringement of a third party's rights, leads to a claim, complaint, administrative report or action against the Maintainers, you shall handle it yourself and hold the Maintainers harmless (including reasonable legal costs), **to the extent the Maintainers themselves did not act intentionally or with gross negligence**.

## 13. Intellectual property and trade marks

13.1 The code is licensed under Apache License 2.0; third-party components and their licences are listed in `NOTICE` (including the MPL-2.0 component Rhino, distributed as a separate artifact, whose file-level copyleft does not extend to this project's source files).

13.2 The name "Read abook", the icons and related marks are outside the code licence; see `TRADEMARK.md`. Derivative builds must use their own name and icons and must not imply official endorsement.

13.3 Third-party names, trade marks and work titles appearing in the Software belong to their respective owners. This project has no affiliation with, sponsorship by, or endorsement of those owners.

13.4 Examples and test data in the repository are a fictional local environment (including a fake test site); they contain no real works or real site credentials.

## 14. Rights complaints and takedown

14.1 **Channel.** A rights holder may raise a complaint via a repository Issue titled "Takedown / 权利主张", or through GitHub's DMCA process. Confidential handling may be requested in the Issue.

14.2 **Materials.** Provide proof of ownership, a precise location (file and line numbers, or exact URLs), contact details, and a statement that the information is accurate and the claim made in good faith. Incomplete submissions may be returned for supplementation.

14.3 **Handling.** The Maintainers will review within a reasonable period and, where the claim is substantiated, remove or amend the repository's own documentation, code or examples.

14.4 **Scope.** This repository hosts no book content and no book sources. Complaints about sources or content that users imported should be directed to the relevant site or that user. This project is not a network service provider; complaints may also be filed directly with GitHub.

## 15. Community and repository conduct

15.1 In Issues, Pull Requests, Discussions, Release comments and other project spaces, you **must not post**:

- book-source subscription links, "book source collections" or lists of free sources;
- pirated resources, cloud-drive links or addresses of infringing sites;
- methods, tools or tutorials for bypassing paywalls, DRM or login verification;
- another person's account, credentials, invitation codes or subscription tokens.

15.2 The technical-neutrality and user-responsibility statements in sections 3 and 4 **do not apply** to such posts: publishing them in project spaces provides guidance or facilities for infringement, and the Maintainers may remove or close the content without prior notice and restrict the account's participation.

15.3 Discussion of rule syntax, troubleshooting, format compatibility and feature requests remains welcome.

## 16. Contributions

16.1 By submitting code, documentation or other material, you represent that you are entitled to submit it, that you license it to this project under Apache License 2.0 (including sublicensing), and that it contains no third-party proprietary code or material you cannot license.

16.2 You retain copyright in your contribution and receive no payment or rights beyond attribution and the licence terms.

16.3 The Maintainers may decline, modify, defer or revert any contribution.

## 17. Changes to these terms

17.1 The Maintainers may revise these terms. Revisions take effect from the date of the commit that publishes them and apply to **new use**, not retroactively.

17.2 Material changes adverse to users will be flagged prominently in `README` or release notes.

17.3 Continued use after a revision constitutes acceptance; if you do not accept it, stop using and delete the Software.

## 18. General

18.1 **Severability and replacement.** If any provision is held invalid, unlawful or unenforceable, the remaining provisions stand, and the invalid provision shall be replaced by one that most closely achieves its purpose while remaining lawful.

18.2 **Entire agreement.** These terms, together with `LICENSE`, `NOTICE` and `TRADEMARK.md`, form the entire agreement between you and this project regarding the Software and supersede prior statements.

18.3 **No waiver.** Failure or delay in enforcing any right is not a waiver of it.

18.4 **Assignment.** The Maintainers may transfer their rights and obligations with the project; you may not transfer your position under these terms.

18.5 **Headings** are for convenience only and do not affect interpretation.

18.6 **Force majeure and third-party causes.** The Maintainers are not liable for interruption or loss caused by force majeure, network failure or the acts of third-party platforms (including GitHub, book-source sites and cloud providers).

18.7 **Not legal advice.** These terms are a general risk-allocation text. They are not legal advice on any specific situation and create no lawyer–client or fiduciary relationship.

## 19. Governing law and disputes

19.1 These terms, and any dispute arising from the Software, are governed by the **laws of the People's Republic of China** (excluding, for this purpose, the laws of the Hong Kong and Macao SARs and of Taiwan), excluding conflict-of-law rules.

19.2 Disputes shall first be addressed in good faith (an Issue in the repository will suffice). If unresolved within sixty (60) days of a written request to negotiate, either party may bring the matter before the **competent court at the Maintainers' place of residence**.

19.3 If you are outside the People's Republic of China, nothing here excludes the protection of mandatory law in your own jurisdiction.

## 20. Language

20.1 The **Chinese version prevails**. This English text is provided for convenience only; in case of inconsistency, [`TERMS.md`](TERMS.md) governs.

---

**Contact**: Issues and Discussions in the GitHub repository `looomix/Read-abook`.
**Related documents**: `LICENSE` (Apache License 2.0), `NOTICE` (third-party components), `TRADEMARK.md` (name and icon policy).
