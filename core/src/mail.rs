// Messages for the phone: a thin UniFFI skin over fe2o3-mail and
// fe2o3-feed.
//
// Nothing is decided here. Decoding a body, deciding what has been read,
// pulling entries out of a feed — that logic is shared with desktop
// kastrup so the two cannot drift, and this file only makes it reachable
// from Kotlin.
//
// One record covers every channel. A feed item is not mail, but it is a
// message: something with a sender, a time, a subject and a body, which
// is all the list and the widget ever ask of it.

use std::collections::HashMap;
use std::sync::Arc;

/// One message as the phone stores and shows it, whatever channel it
/// came from. Bodies are kept raw so the decode happens on display and a
/// re-decode costs nothing if the rules improve.
#[derive(Debug, Clone, PartialEq, Default, serde::Serialize, serde::Deserialize, uniffi::Record)]
pub struct Message {
    /// The identity: an RFC822 Message-ID for mail (which survives
    /// maildir, IMAP and this phone, and is the key read state is agreed
    /// on), or the feed entry's own id.
    pub message_id: String,
    /// Which channel this came down. "mail" or "rss".
    ///
    /// Defaulted, like every field added after the first release: the
    /// store on disk was written before this existed, and a field serde
    /// cannot find fails the whole parse — which empties the store, and
    /// with it the read marks, the removed list and the lot.
    #[serde(default = "default_source")]
    pub source: String,
    /// Where to go to read the whole thing. Feeds only; mail is here.
    #[serde(default)]
    pub link: String,
    /// The IMAP UID, mail only. Searching the server for a Message-ID is
    /// a guess that sometimes comes back empty; a UID is the server's own
    /// handle on the message and always finds it.
    #[serde(default)]
    pub uid: u64,
    /// Which account it arrived in, so a reply can go back out the same way.
    pub account: String,
    pub folder: String,
    pub from: String,
    pub to: String,
    pub subject: String,
    /// Unix seconds.
    pub date: i64,
    /// The raw body, still encoded. `body_text` turns it into something
    /// to read.
    pub raw: String,
    #[serde(default)]
    pub html: String,
    #[serde(default)]
    pub has_attachments: bool,
}

/// Anything written before there were channels was mail.
fn default_source() -> String { "mail".to_string() }

#[uniffi::export]
pub fn parse_messages(json: String) -> Vec<Message> {
    serde_json::from_str(&json).unwrap_or_default()
}

#[uniffi::export]
pub fn serialize_messages(messages: Vec<Message>) -> String {
    serde_json::to_string(&messages).unwrap_or_else(|_| "[]".into())
}

/// The readable text of a message.
#[uniffi::export]
pub fn mail_body_text(raw: String, html: String) -> String {
    let fallback = if html.trim().is_empty() { None } else { Some(html.as_str()) };
    mail::body_text(&raw, fallback)
}

/// Decode RFC 2047 encoded words in a header (`=?UTF-8?B?...?=`).
#[uniffi::export]
pub fn mail_decode_header(s: String) -> String {
    mail::decode_rfc2047(&s)
}

/// Parse a feed into messages. The entry's HTML becomes the body, so
/// the same reader renders it — no second display path for a second
/// channel.
#[uniffi::export]
pub fn parse_feed(xml: String, feed_title: String, feed_url: String) -> Vec<Message> {
    feed::parse(&xml, &feed_title, &feed_url).into_iter().map(|i| Message {
        message_id: i.id,
        source: "rss".into(),
        link: i.link,
        account: i.feed_title.clone(),
        folder: i.feed_url,
        // The feed in the sender slot, not the poster. A list is scanned
        // by where a thing came from, and "Lobsters" or "HP Forum" tells
        // you that; /u/GlitteringHotel8383 does not. The author is still
        // carried, and the reader shows it.
        from: i.feed_title,
        to: i.author,
        subject: if i.title.is_empty() { "(untitled)".into() } else { i.title },
        date: i.published,
        // Nothing raw to keep: the entry arrived as HTML and that is all
        // there is. body_text falls back to it and renders it as text.
        raw: String::new(),
        html: i.html,
        has_attachments: false,
        uid: 0,
    }).collect()
}

/// Parse a Discord channel's messages into messages.
///
/// The date parser is fe2o3-feed's: Discord stamps ISO 8601 and so does
/// Atom, and a third copy of that arithmetic is a third chance to get a
/// timezone offset wrong.
///
/// Newest first, like everything else in the list.
#[uniffi::export]
pub fn parse_discord(json: String, channel_name: String, channel_id: String) -> Vec<Message> {
    let Ok(items) = serde_json::from_str::<Vec<serde_json::Value>>(&json) else {
        return Vec::new();
    };
    let mut out: Vec<Message> = items.iter().filter_map(|m| {
        let id = m.get("id")?.as_str()?;
        let content = m.get("content").and_then(|v| v.as_str()).unwrap_or("");
        let author = m.get("author");
        let name = author
            .and_then(|a| a.get("global_name").and_then(|v| v.as_str()))
            .or_else(|| author.and_then(|a| a.get("username").and_then(|v| v.as_str())))
            .unwrap_or("someone");
        let atts = m.get("attachments").and_then(|v| v.as_array())
            .map(|a| a.len()).unwrap_or(0);
        // Chat has no subject line; the message is the subject. An
        // attachment-only post would otherwise be a blank row.
        let subject = if !content.is_empty() {
            content.lines().next().unwrap_or(content).to_string()
        } else if atts > 0 {
            format!("({} attachment(s))", atts)
        } else {
            "(empty)".to_string()
        };
        Some(Message {
            message_id: format!("discord_{}", id),
            source: "discord".into(),
            link: String::new(),
            uid: 0,
            account: channel_name.clone(),
            folder: channel_id.clone(),
            from: name.to_string(),
            to: String::new(),
            subject,
            date: m.get("timestamp").and_then(|v| v.as_str())
                .and_then(feed::parse_date).unwrap_or(0),
            raw: content.to_string(),
            html: String::new(),
            has_attachments: atts > 0,
        })
    }).collect();
    out.sort_by(|a, b| b.date.cmp(&a.date));
    out
}

/// The newest id in a batch, for the next fetch to ask after. Discord
/// ids are snowflakes: bigger is later, so this is a max, not a first.
#[uniffi::export]
pub fn discord_latest_id(messages: Vec<Message>) -> String {
    messages.iter()
        .filter_map(|m| m.message_id.strip_prefix("discord_"))
        .filter_map(|s| s.parse::<u64>().ok())
        .max()
        .map(|v| v.to_string())
        .unwrap_or_default()
}

/// Parse one captured notification from the relay app into a message.
///
/// The relay writes `{"platform","thread_key","sender","text","timestamp"}`
/// per notification, the same shape kastrup's gateway source reads on
/// the laptop.
///
/// What this can and cannot be is worth stating: a notification carries
/// a sender and a preview, so that is the whole message. No history, no
/// thread, and nothing that never raised a notification.
///
/// `file_id` is the name relay gave the file, which carries milliseconds
/// and a random tail and so is unique per notification. It is the
/// identity, because nothing inside the file is: two notifications from
/// the same chat in the same second whose texts are the same length were
/// one message to the old rule, and two rows under one id is a crash in
/// the list.
#[uniffi::export]
pub fn parse_gateway(json: String, file_id: String) -> Option<Message> {
    let v: serde_json::Value = serde_json::from_str(&json).ok()?;
    let platform = v.get("platform")?.as_str()?.to_string();
    let thread = v.get("thread_key").and_then(|x| x.as_str()).unwrap_or("").to_string();
    let text = v.get("text").and_then(|x| x.as_str()).unwrap_or("").to_string();
    let sender = v.get("sender").and_then(|x| x.as_str())
        .filter(|s| !s.is_empty())
        .unwrap_or(&thread).to_string();
    let ts = v.get("timestamp").and_then(|x| x.as_i64()).unwrap_or(0);
    // An id inside the file wins, then the file's own name. The shape of
    // the message is the last resort, and only because a caller with no
    // name to give must still get something back.
    let id = v.get("id").and_then(|x| x.as_str()).map(str::to_string)
        .filter(|s| !s.is_empty())
        .or(Some(file_id).filter(|s| !s.is_empty()))
        .unwrap_or_else(|| format!("{}:{}:{}:{}", platform, thread, ts, text.len()));
    Some(Message {
        message_id: format!("gw_{}", id),
        source: platform.clone(),
        link: String::new(),
        uid: 0,
        account: thread.clone(),
        folder: platform,
        from: sender,
        to: thread,
        subject: if text.is_empty() { "(no text)".into() }
                 else { text.lines().next().unwrap_or(&text).to_string() },
        date: ts,
        raw: text,
        html: String::new(),
        has_attachments: false,
    })
}

/// The mail as it was sent, for the "Show pictures" view: the HTML part
/// with its inline pictures in place. A feed entry has its HTML already,
/// in `html`. Empty when there is none.
#[uniffi::export]
pub fn mail_html(raw: String, html: String) -> String {
    mail::attach::html(&raw).unwrap_or(html)
}

/// One attachment, without its contents.
#[derive(Debug, Clone, PartialEq, Default, uniffi::Record)]
pub struct MailAttachment {
    pub filename: String,
    pub mime_type: String,
    /// Decoded size in bytes.
    pub size: u64,
}

/// What a message carries, names and sizes only.
#[uniffi::export]
pub fn mail_attachments(raw: String) -> Vec<MailAttachment> {
    mail::attach::list(&raw).into_iter()
        .map(|a| MailAttachment { filename: a.filename, mime_type: a.mime_type, size: a.size })
        .collect()
}

/// The contents of one, by its index in [`mail_attachments`]. Kept
/// separate so drawing a list never marshals a 10 MB photo.
#[uniffi::export]
pub fn mail_attachment_bytes(raw: String, index: u32) -> Vec<u8> {
    mail::attach::bytes(&raw, index as usize).unwrap_or_default()
}

/// One device's read-state file, flattened for the FFI.
#[derive(Debug, Clone, PartialEq, Default, uniffi::Record)]
pub struct ReadMark {
    pub message_id: String,
    pub read: bool,
    pub ts: i64,
}

fn to_marks(v: Vec<ReadMark>) -> mail::read_state::Marks {
    v.into_iter()
        .map(|m| (m.message_id, mail::read_state::Mark { read: m.read, ts: m.ts }))
        .collect()
}

fn from_marks(m: mail::read_state::Marks) -> Vec<ReadMark> {
    let mut out: Vec<ReadMark> = m.into_iter()
        .map(|(message_id, v)| ReadMark { message_id, read: v.read, ts: v.ts })
        .collect();
    out.sort_by(|a, b| b.ts.cmp(&a.ts));
    out
}

#[uniffi::export]
pub fn parse_read_marks(json: String) -> Vec<ReadMark> {
    from_marks(mail::read_state::parse(&json))
}

#[uniffi::export]
pub fn serialize_read_marks(marks: Vec<ReadMark>) -> String {
    mail::read_state::serialize(&to_marks(marks))
}

/// Merge every device's file. Newest timestamp per message wins.
#[uniffi::export]
pub fn merge_read_marks(files: Vec<String>) -> Vec<ReadMark> {
    let mut all: mail::read_state::Marks = HashMap::new();
    for json in &files {
        mail::read_state::merge_into(&mut all, mail::read_state::parse(json));
    }
    from_marks(all)
}

/// Has this message been read? Unknown means unread.
#[uniffi::export]
pub fn is_mail_read(marks: Vec<ReadMark>, message_id: String) -> bool {
    to_marks(marks).get(&message_id).map(|m| m.read).unwrap_or(false)
}

/// Record an explicit mark. This phone publishes ONLY these — opening a
/// message writes nothing, which is what keeps the laptop authoritative.
#[uniffi::export]
pub fn set_read_mark(marks: Vec<ReadMark>, message_id: String, read: bool, now: i64) -> Vec<ReadMark> {
    let mut m = to_marks(marks);
    mail::read_state::set(&mut m, &message_id, read, now);
    from_marks(m)
}

// ---------- replying and forwarding ----------
//
// What goes in the reply, and how it is addressed, is decided here and
// nowhere in Kotlin: the same prefixes, the same "On …, X wrote:" line
// and the same forward fences as desktop kastrup, so a mail answered
// from the phone threads and reads exactly like one answered from the
// laptop. Kotlin only carries the result to a socket.

/// What a reply or a forward starts from. The user edits it, then the
/// shell sends it.
#[derive(Debug, Clone, PartialEq, Default, uniffi::Record)]
pub struct Draft {
    pub to: String,
    pub cc: String,
    pub subject: String,
    /// Empty for a chat reply; a quoted or forwarded block for mail.
    pub body: String,
    /// Bare Message-ID the reply answers. Empty when there is none.
    pub in_reply_to: String,
    /// The `References` header to send: the original's chain plus the
    /// original itself, angle brackets included.
    pub references: String,
}

/// The inline-forward fences, verbatim from desktop kastrup.
const FWD_BEGIN: &str = "---------- Forwarded message ----------\n";
const FWD_END: &str = "-------- End forwarded message --------\n";

/// One header out of a raw RFC822 message, unfolded and decoded. Only
/// the header block is searched, so a quoted "To:" in the body cannot
/// be mistaken for the real one.
fn header(raw: &str, name: &str) -> String {
    let end = mail::body_after_headers(raw);
    let head = &raw[..end.min(raw.len())];
    let mut out: Option<String> = None;
    for line in head.lines() {
        if let Some(cur) = out.as_mut() {
            if line.starts_with(' ') || line.starts_with('\t') {
                cur.push(' ');
                cur.push_str(line.trim());
                continue;
            }
            break;
        }
        if line.len() > name.len() + 1
            && line.as_bytes()[name.len()] == b':'
            && line[..name.len()].eq_ignore_ascii_case(name)
        {
            out = Some(line[name.len() + 1..].trim().to_string());
        }
    }
    out.map(|s| mail::decode_rfc2047(&s)).unwrap_or_default()
}

/// Does the subject already carry one of these prefixes? Case does not
/// matter: "RE:" and "re:" are both a reply.
fn has_prefix(subject: &str, prefixes: &[&str]) -> bool {
    let lower = subject.trim_start().to_ascii_lowercase();
    prefixes.iter().any(|p| lower.starts_with(p))
}

/// The bare address inside "Name <addr>", lowercased for comparison.
fn bare_address(s: &str) -> String {
    let s = s.trim();
    match (s.rfind('<'), s.rfind('>')) {
        (Some(a), Some(b)) if a < b => s[a + 1..b].trim().to_ascii_lowercase(),
        _ => s.to_ascii_lowercase(),
    }
}

/// A reply to `m`, addressed the way desktop kastrup addresses it.
///
/// `date` is the original's timestamp already written out by the shell,
/// in the phone's own zone; the core has no clock and no zone table.
///
/// Reply-all puts the original sender in To and everyone else the mail
/// went to in Cc, minus the replying account and minus the sender, who
/// is already in To. Chat replies (Discord, a relayed notification)
/// carry no quote: the platform shows the thread itself.
#[uniffi::export]
pub fn compose_reply(m: Message, all: bool, date: String) -> Draft {
    let subject = if has_prefix(&m.subject, &["re:", "sv:", "svar:", "aw:"]) {
        m.subject.clone()
    } else {
        format!("Re: {}", m.subject)
    };
    if m.source != "mail" {
        return Draft { to: m.from.clone(), subject, ..Default::default() };
    }

    let cc = if all {
        let own = m.account.to_ascii_lowercase();
        let sender = bare_address(&m.from);
        let to_hdr = header(&m.raw, "To");
        let to_list = if to_hdr.is_empty() { m.to.as_str() } else { to_hdr.as_str() };
        let cc_hdr = header(&m.raw, "Cc");
        to_list.split(',').chain(cc_hdr.split(','))
            .map(str::trim)
            .filter(|a| !a.is_empty())
            .filter(|a| {
                let bare = bare_address(a);
                bare != own && bare != sender
            })
            .collect::<Vec<_>>()
            .join(", ")
    } else {
        String::new()
    };

    let mut body = String::new();
    body.push_str(&format!("\n\nOn {}, {} wrote:\n", date, m.from));
    let html = if m.html.trim().is_empty() { None } else { Some(m.html.as_str()) };
    for line in mail::body_text(&m.raw, html).lines() {
        body.push_str("> ");
        body.push_str(line);
        body.push('\n');
    }

    // A UID-keyed id is the phone's own stand-in, not a Message-ID; the
    // recipient could thread nothing on it.
    let mid = if m.message_id.starts_with("uid:") { String::new() } else { m.message_id.clone() };
    let references = if mid.is_empty() {
        String::new()
    } else {
        let mut refs: Vec<String> = header(&m.raw, "References")
            .split_whitespace().map(str::to_string).collect();
        refs.push(format!("<{}>", mid));
        refs.join(" ")
    };

    Draft { to: m.from.clone(), cc, subject, body, in_reply_to: mid, references }
}

/// `m` forwarded as mail, inline, between the same fences the laptop
/// uses. Any channel can be forwarded: a feed entry carries its link
/// too, since that is the whole of what a feed entry is for.
#[uniffi::export]
pub fn compose_forward(m: Message, date: String) -> Draft {
    let subject = if has_prefix(&m.subject, &["fwd:", "fw:", "vs:"]) {
        m.subject.clone()
    } else {
        format!("Fwd: {}", m.subject)
    };
    let html = if m.html.trim().is_empty() { None } else { Some(m.html.as_str()) };
    let content = mail::mime::normalize_line_endings(mail::body_text(&m.raw, html));

    let mut body = String::from("\n\n");
    body.push_str(FWD_BEGIN);
    body.push_str(&format!("From: {}\n", m.from));
    body.push_str(&format!("Date: {}\n", date));
    body.push_str(&format!("Subject: {}\n", m.subject));
    if !m.link.is_empty() {
        body.push_str(&format!("Link: {}\n", m.link));
    }
    body.push('\n');
    body.push_str(&content);
    if !content.ends_with('\n') { body.push('\n'); }
    body.push_str(FWD_END);

    Draft { subject, body, ..Default::default() }
}

// ---------- the laptop's views ----------

/// One of kastrup's views, as the phone shows it.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct LaptopView {
    /// The key that opens it on the laptop, "1" to "9" or "0".
    pub key: String,
    pub name: String,
    /// The laptop's 256-colour number for its top bar; empty for none.
    pub colour: String,
}

/// kastrup's views, from the `mail-views-<host>.json` it writes in the
/// shared folder. Mail goes by the laptop's own list, which knows the
/// folders the phone never sees. What the phone fetches itself (chats,
/// feeds, mail the laptop has not seen yet) goes by the view's rules,
/// read here the way kastrup reads them.
#[derive(uniffi::Object)]
pub struct LaptopViews {
    views: Vec<LaptopView>,
    /// Per view, its branches; a branch is rules that all apply.
    branches: Vec<Vec<Vec<serde_json::Value>>>,
    /// Source id → kastrup plugin type ("maildir", "rss", "gateway", …).
    sources: HashMap<i64, String>,
    /// Message-ID → the keys of the views the laptop files it under.
    mail: HashMap<String, Vec<String>>,
    /// The laptop's save folders (`s1`, `s2`, …), sorted by key.
    save: Vec<SaveFolder>,
}

/// A folder the laptop's `s` saves to: its key ("1") and short name.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct SaveFolder {
    pub key: String,
    pub name: String,
}

#[uniffi::export]
impl LaptopViews {
    /// Nothing at all from a file that does not parse, so the phone falls
    /// back to its own views rather than showing empty ones.
    #[uniffi::constructor]
    pub fn new(json: String) -> Arc<Self> {
        let v: serde_json::Value = serde_json::from_str(&json).unwrap_or_default();
        let mut views = Vec::new();
        let mut branches = Vec::new();
        for item in v["views"].as_array().into_iter().flatten() {
            let text = |k: &str| item[k].as_str().unwrap_or("").to_string();
            let key = text("key");
            if key.is_empty() { continue; }
            views.push(LaptopView { key, name: text("name"), colour: text("colour") });
            let f = &item["filters"];
            // kastrup's rule: branches win over a plain rule list.
            let rules = |b: &serde_json::Value| b["rules"].as_array().cloned().unwrap_or_default();
            branches.push(match f["branches"].as_array() {
                Some(bs) => bs.iter().map(rules).collect(),
                None => vec![rules(f)],
            });
        }
        let sources = v["sources"].as_object().into_iter().flatten()
            .filter_map(|(id, kind)| Some((id.parse().ok()?, kind.as_str()?.to_string())))
            .collect();
        let mail = v["mail"].as_object().into_iter().flatten()
            .map(|(mid, keys)| (mid.clone(), keys.as_array().into_iter().flatten()
                .filter_map(|k| k.as_str().map(str::to_string)).collect()))
            .collect();
        let mut save: Vec<SaveFolder> = v["save"].as_object().into_iter().flatten()
            .filter_map(|(k, n)| Some(SaveFolder { key: k.clone(), name: n.as_str()?.to_string() }))
            .collect();
        save.sort_by(|a, b| a.key.cmp(&b.key));
        Arc::new(LaptopViews { views, branches, sources, mail, save })
    }

    pub fn views(&self) -> Vec<LaptopView> {
        self.views.clone()
    }

    pub fn save_folders(&self) -> Vec<SaveFolder> {
        self.save.clone()
    }

    /// The keys of the views a message is in. Mail the laptop knows goes
    /// by its list; anything else by the rules. A mail that came while the
    /// laptop sleeps (after `asleep_since`, see [`laptop_asleep_since`])
    /// and that no rule takes goes in the first view, as the laptop files
    /// unmatched mail in its main folder. Claudia's mail of 13 Dec 2026
    /// came with the laptop asleep, was in no view, and got no notice.
    pub fn keys_for(&self, message_id: String, source: String, from: String, subject: String,
                    date: i64, asleep_since: i64) -> Vec<String> {
        if let Some(keys) = self.mail.get(&message_id) {
            return keys.clone();
        }
        let m = Facts { message_id: &message_id, source: &source, from: &from, subject: &subject };
        let keys: Vec<String> = self.views.iter().zip(&self.branches)
            .filter(|(_, bs)| bs.iter().any(|rules| rules.iter().all(|r| self.rule_holds(r, &m))))
            .map(|(v, _)| v.key.clone())
            .collect();
        let slept_through = asleep_since > 0 && date > asleep_since;
        match self.views.first() {
            Some(first) if keys.is_empty() && source == "mail" && slept_through => vec![first.key.clone()],
            _ => keys,
        }
    }
}

/// The laptop writes its `awake-<host>` file every ten minutes while
/// kastrup runs. Silent for longer than this, it is taken to be asleep.
const ASLEEP_AFTER: i64 = 25 * 60;

/// When the laptop went quiet (`awake_at`, its last awake file, in unix
/// seconds) if it is asleep now, else 0. 0 too with no file at all, as
/// from a kastrup too old to write one.
#[uniffi::export]
pub fn laptop_asleep_since(awake_at: i64, now: i64) -> i64 {
    if awake_at > 0 && now - awake_at > ASLEEP_AFTER { awake_at } else { 0 }
}

/// A terminal's 256-colour number as 0xRRGGBB, the way xterm draws it:
/// 16 base colours, a 6×6×6 cube, then 24 greys. None for an empty or
/// unknown number, so a view without a colour gets the default.
#[uniffi::export]
pub fn xterm_colour(code: String) -> Option<u32> {
    const BASE: [u32; 16] = [
        0x000000, 0x800000, 0x008000, 0x808000, 0x000080, 0x800080, 0x008080, 0xc0c0c0,
        0x808080, 0xff0000, 0x00ff00, 0xffff00, 0x0000ff, 0xff00ff, 0x00ffff, 0xffffff,
    ];
    let n: u32 = code.trim().parse().ok().filter(|n| *n < 256)?;
    Some(match n {
        0..=15 => BASE[n as usize],
        16..=231 => {
            let level = |v: u32| if v == 0 { 0 } else { 55 + 40 * v };
            let i = n - 16;
            (level(i / 36) << 16) | (level(i / 6 % 6) << 8) | level(i % 6)
        }
        _ => { let g = 8 + 10 * (n - 232); (g << 16) | (g << 8) | g }
    })
}

/// What the phone knows of a message that a view's rules can ask about.
struct Facts<'a> {
    message_id: &'a str,
    source: &'a str,
    from: &'a str,
    subject: &'a str,
}

impl LaptopViews {
    /// One rule, as kastrup's SQL reads it. A folder the phone cannot know
    /// never matches; read state is the Unread chip's business, so it is
    /// left out; a field kastrup ignores is ignored here too.
    fn rule_holds(&self, rule: &serde_json::Value, m: &Facts) -> bool {
        let value = &rule["value"];
        let words = || value.as_str().unwrap_or("").split('|')
            .map(|w| w.trim().to_lowercase()).filter(|w| !w.is_empty()).collect::<Vec<_>>();
        let has_any = |text: &str| { let t = text.to_lowercase(); words().iter().any(|w| t.contains(w)) };
        match rule["field"].as_str().unwrap_or("") {
            "folder" | "starred" => false,
            "read" => true,
            "sender" => has_any(m.from),
            "subject" => has_any(m.subject),
            "platform" => value.as_str() == Some(m.source),
            "source_id" => value.as_i64().and_then(|id| self.sources.get(&id))
                .is_some_and(|kind| came_by(kind, m)),
            "source_type" => value.as_str().is_some_and(|kind| came_by(kind, m)),
            _ => true,
        }
    }
}

/// Whether a message on the phone came the way a kastrup source of this
/// plugin type brings it. A relayed chat's id starts with "gw_", which is
/// how a Discord DM from the relay is told from the bot's channels.
fn came_by(kind: &str, m: &Facts) -> bool {
    let relayed = m.message_id.starts_with("gw_");
    match kind {
        "maildir" => m.source == "mail",
        "rss" => m.source == "rss",
        "gateway" => relayed,
        "discord" => m.source == "discord" && !relayed,
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const VIEWS: &str = r#"{
      "views": [
        {"key":"1","name":"Me","colour":"130","filters":{"rules":[{"field":"folder","op":"=","value":"Me"}]}},
        {"key":"4","name":"Phone","colour":"129","filters":{"rules":[{"field":"source_id","op":"=","value":11}]}},
        {"key":"5","name":"Family","colour":"53","filters":{"rules":[{"field":"sender","op":"like","value":"Alice|Bob "}]}},
        {"key":"6","name":"Messenger","colour":"33","filters":{"branches":[
          {"rules":[{"field":"platform","op":"=","value":"messenger"}]},
          {"rules":[{"field":"subject","op":"like","value":"ping"},{"field":"source_id","op":"=","value":4}]}]}}
      ],
      "sources": {"4":"rss","11":"gateway"},
      "mail": {"a@x":["1","5"]},
      "save": {"2":"Work.Archive","1":"Personal"}
    }"#;

    /// Keys with the laptop awake.
    fn keys(v: &LaptopViews, id: &str, source: &str, from: &str, subject: &str) -> Vec<String> {
        v.keys_for(id.into(), source.into(), from.into(), subject.into(), 2_000, 0)
    }

    #[test]
    fn mail_the_laptop_knows_goes_by_its_list() {
        let v = LaptopViews::new(VIEWS.into());
        assert_eq!(v.views().iter().map(|x| x.name.as_str()).collect::<Vec<_>>(), ["Me", "Phone", "Family", "Messenger"]);
        assert_eq!(keys(&v, "a@x", "mail", "Bob <b@x>", "Hi"), ["1", "5"]);
    }

    #[test]
    fn what_the_laptop_has_not_seen_goes_by_the_rules() {
        let v = LaptopViews::new(VIEWS.into());
        // A folder rule cannot match on the phone; a sender rule can.
        assert!(keys(&v, "new@x", "mail", "Carol <c@x>", "Hi").is_empty());
        assert_eq!(keys(&v, "new@x", "mail", "alice <a@x>", "Hi"), ["5"]);
        // A relayed chat: the Phone view by source, Messenger by platform.
        assert_eq!(keys(&v, "gw_123", "messenger", "Alice", "hei"), ["4", "5", "6"]);
        // The second branch needs both its rules.
        assert_eq!(keys(&v, "f1", "rss", "Blog", "a ping"), ["6"]);
        assert!(keys(&v, "f2", "rss", "Blog", "nothing").is_empty());
    }

    #[test]
    fn mail_that_came_while_the_laptop_slept_goes_in_the_first_view() {
        let v = LaptopViews::new(VIEWS.into());
        let at = |id: &str, source: &str, date: i64, asleep: i64| {
            v.keys_for(id.into(), source.into(), "Carol <c@x>".into(), "Hi".into(), date, asleep)
        };
        // The laptop went quiet at 1 000; a mail came at 2 000.
        assert_eq!(at("new@x", "mail", 2_000, 1_000), ["1"]);
        // One from before it slept is one it saw and filed elsewhere.
        assert!(at("old@x", "mail", 900, 1_000).is_empty());
        // A feed is no mail, and the laptop's own list still wins.
        assert!(at("f3", "rss", 2_000, 1_000).is_empty());
        assert_eq!(at("a@x", "mail", 2_000, 1_000), ["1", "5"]);
        // Awake for 25 minutes after its last awake file; no file, never asleep.
        assert_eq!(laptop_asleep_since(1_000, 1_000 + 25 * 60), 0);
        assert_eq!(laptop_asleep_since(1_000, 1_001 + 25 * 60), 1_000);
        assert_eq!(laptop_asleep_since(0, 99_999), 0);
    }

    #[test]
    fn the_save_folders_come_in_key_order() {
        let v = LaptopViews::new(VIEWS.into());
        let got: Vec<(String, String)> = v.save_folders().into_iter().map(|f| (f.key, f.name)).collect();
        assert_eq!(got, [("1".into(), "Personal".into()), ("2".into(), "Work.Archive".into())]);
        assert!(LaptopViews::new("{}".into()).save_folders().is_empty());
    }

    #[test]
    fn a_256_colour_comes_out_as_xterm_draws_it() {
        assert_eq!(xterm_colour("130".into()), Some(0xaf5f00), "view 1, dark orange");
        assert_eq!(xterm_colour("24".into()), Some(0x005f87));
        assert_eq!(xterm_colour("9".into()), Some(0xff0000));
        assert_eq!(xterm_colour("244".into()), Some(0x808080));
        assert_eq!(xterm_colour("".into()), None);
        assert_eq!(xterm_colour("300".into()), None);
    }

    #[test]
    fn a_file_that_does_not_parse_gives_no_views() {
        assert!(LaptopViews::new("not json".into()).views().is_empty());
    }

    #[test]
    fn a_mail_round_trips() {
        let m = Message {
            message_id: "a@x".into(), source: "mail".into(), link: String::new(), uid: 0,
            account: "alice@example.com".into(),
            folder: "INBOX".into(), from: "Someone <s@x>".into(), to: "me@x".into(),
            subject: "Hei".into(), date: 100, raw: "Hei\n".into(),
            html: String::new(), has_attachments: false,
        };
        let back = parse_messages(serialize_messages(vec![m.clone()]));
        assert_eq!(back, vec![m]);
    }

    #[test]
    fn opening_writes_nothing_and_marking_writes_a_state() {
        // The phone's own file starts empty and stays empty until asked.
        let mine: Vec<ReadMark> = Vec::new();
        assert!(!is_mail_read(mine.clone(), "a@x".into()));
        let mine = set_read_mark(mine, "a@x".into(), true, 200);
        assert!(is_mail_read(mine.clone(), "a@x".into()));
        // And the laptop's file merges in on top.
        let merged = merge_read_marks(vec![
            serialize_read_marks(mine),
            r#"{"a@x": {"read": false, "ts": 300}}"#.into(),
        ]);
        assert!(!is_mail_read(merged, "a@x".into()), "the newer state wins");
    }

    #[test]
    fn a_store_written_before_channels_existed_still_loads() {
        // The regression that emptied a phone: source and link were added
        // without defaults, so every message already on disk failed to
        // parse and the store came back empty.
        let old = r#"[{"message_id":"a@x","account":"me@x","folder":"INBOX",
            "from":"S","to":"me@x","subject":"Hi","date":100,"raw":"Hei"}]"#;
        let back = parse_messages(old.into());
        assert_eq!(back.len(), 1, "an older store must still load");
        assert_eq!(back[0].source, "mail");
        assert_eq!(back[0].subject, "Hi");
    }

    #[test]
    fn a_captured_notification_becomes_a_message() {
        let json = r#"{"platform":"whatsapp","thread_key":"Alice","sender":"Alice",
                       "text":"hei\nder","timestamp":1716900000}"#;
        let m = parse_gateway(json.into(), "f1".into()).unwrap();
        assert_eq!(m.source, "whatsapp", "the platform IS the channel");
        assert_eq!(m.from, "Alice");
        assert_eq!(m.subject, "hei", "the first line, as with any chat");
        assert_eq!(m.date, 1716900000);
        assert!(m.message_id.starts_with("gw_"));
    }

    #[test]
    fn two_notifications_one_second_apart_stay_two_messages() {
        // Workspace hides the content of a sensitive notification, so
        // several in a row are the same platform, the same empty thread
        // and the same text length. Keyed on that, they were one message
        // twice over, and the list crashed on the repeated key.
        let json = r#"{"platform":"workspace","thread_key":"","sender":"",
                       "text":"Sensitive notification content hidden","timestamp":1789124120}"#;
        let a = parse_gateway(json.into(), "workspace-1789124120652-2e250af1".into()).unwrap();
        let b = parse_gateway(json.into(), "workspace-1789124120804-6caa0edb".into()).unwrap();
        assert_ne!(a.message_id, b.message_id);
    }

    #[test]
    fn an_id_inside_the_file_still_wins() {
        let json = r#"{"platform":"sms","thread_key":"A","text":"hi","id":"abc"}"#;
        assert_eq!(parse_gateway(json.into(), "some-file".into()).unwrap().message_id, "gw_abc");
    }

    #[test]
    fn a_notification_with_no_sender_falls_back_to_the_thread() {
        let json = r#"{"platform":"sms","thread_key":"+4712345678","text":"hi"}"#;
        assert_eq!(parse_gateway(json.into(), "f1".into()).unwrap().from, "+4712345678");
    }

    #[test]
    fn rubbish_is_not_a_message() {
        assert!(parse_gateway("not json".into(), "f1".into()).is_none());
        assert!(parse_gateway("{}".into(), "f1".into()).is_none());
    }

    #[test]
    fn a_discord_post_becomes_a_message() {
        let json = r#"[
          {"id":"200","content":"Second\nline two","timestamp":"2026-04-03T09:15:00.000000+00:00",
           "author":{"username":"u","global_name":"Someone"},"attachments":[]},
          {"id":"100","content":"","timestamp":"2026-04-03T08:00:00.000000+00:00",
           "author":{"username":"u2"},"attachments":[{"filename":"a.png"}]}
        ]"#;
        let msgs = parse_discord(json.into(), "#tekst".into(), "123".into());
        assert_eq!(msgs.len(), 2);
        assert_eq!(msgs[0].source, "discord");
        assert_eq!(msgs[0].from, "Someone", "the display name beats the handle");
        assert_eq!(msgs[0].subject, "Second", "the first line is the subject");
        assert_eq!(msgs[0].date, 1775207700);
        assert_eq!(msgs[1].from, "u2", "no display name: the handle stands in");
        assert_eq!(msgs[1].subject, "(1 attachment(s))");
        assert!(msgs[1].has_attachments);
        // Snowflakes: the max, not the first in the array.
        assert_eq!(discord_latest_id(msgs), "200");
    }

    #[test]
    fn a_feed_entry_becomes_a_message() {
        let xml = r#"<rss><channel><item><title>Post</title>
            <link>https://example.com/1</link>
            <description>&lt;p&gt;Body&lt;/p&gt;</description>
            <pubDate>Thu, 3 Apr 2026 07:15:00 +0000</pubDate></item></channel></rss>"#;
        let msgs = parse_feed(xml.into(), "Example".into(), "u".into());
        assert_eq!(msgs.len(), 1);
        assert_eq!(msgs[0].source, "rss");
        assert_eq!(msgs[0].subject, "Post");
        assert_eq!(msgs[0].from, "Example", "the feed, not the author");
        assert_eq!(msgs[0].link, "https://example.com/1");
        assert_eq!(msgs[0].date, 1775200500);
        // The same reader renders it: no raw part, so the HTML is used.
        assert!(mail_body_text(msgs[0].raw.clone(), msgs[0].html.clone()).contains("Body"));
    }

    #[test]
    fn attachments_are_listed_then_fetched() {
        let raw = "Content-Type: multipart/mixed; boundary=b\r\n\r\n\
            --b\r\nContent-Type: text/plain\r\n\r\nSee attached.\r\n\
            --b\r\nContent-Disposition: attachment; filename=\"a.txt\"\r\n\
            Content-Transfer-Encoding: base64\r\n\r\naGkh\r\n--b--\r\n";
        let list = mail_attachments(raw.into());
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].filename, "a.txt");
        assert_eq!(mail_attachment_bytes(raw.into(), 0), b"hi!".to_vec());
    }

    #[test]
    fn a_body_decodes_through_the_shared_crate() {
        let out = mail_body_text("Hei =C3=A5 =\nder\n".into(), String::new());
        assert!(out.contains("Hei å der"), "got {:?}", out);
    }

    fn a_mail() -> Message {
        Message {
            message_id: "orig@x".into(), source: "mail".into(), link: String::new(), uid: 7,
            account: "me@isene.com".into(), folder: "INBOX".into(),
            from: "Alice <alice@x>".into(),
            to: "me@isene.com, Bob <bob@x>".into(),
            subject: "Plans".into(), date: 100,
            raw: "From: Alice <alice@x>\r\nTo: me@isene.com, Bob <bob@x>\r\nCc: Carol <carol@x>\r\n\
                  References: <root@x> <mid@x>\r\nSubject: Plans\r\n\
                  Content-Type: text/plain; charset=utf-8\r\n\r\nSee you at nine.\r\n".into(),
            html: String::new(), has_attachments: false,
        }
    }

    #[test]
    fn a_reply_quotes_and_threads() {
        let d = compose_reply(a_mail(), false, "2026-08-26 09:00".into());
        assert_eq!(d.to, "Alice <alice@x>");
        assert_eq!(d.cc, "");
        assert_eq!(d.subject, "Re: Plans");
        assert_eq!(d.body, "\n\nOn 2026-08-26 09:00, Alice <alice@x> wrote:\n> See you at nine.\n");
        assert_eq!(d.in_reply_to, "orig@x");
        assert_eq!(d.references, "<root@x> <mid@x> <orig@x>");
    }

    #[test]
    fn reply_all_keeps_everyone_but_me_and_the_sender() {
        let d = compose_reply(a_mail(), true, "".into());
        assert_eq!(d.to, "Alice <alice@x>");
        assert_eq!(d.cc, "Bob <bob@x>, Carol <carol@x>");
    }

    #[test]
    fn a_prefix_already_there_is_not_doubled() {
        let mut m = a_mail();
        m.subject = "SV: Plans".into();
        assert_eq!(compose_reply(m.clone(), false, "".into()).subject, "SV: Plans");
        m.subject = "Fwd: Plans".into();
        assert_eq!(compose_forward(m, "".into()).subject, "Fwd: Plans");
    }

    #[test]
    fn a_chat_reply_carries_no_quote_and_no_headers() {
        let mut m = a_mail();
        m.source = "discord".into();
        m.message_id = "discord_1".into();
        let d = compose_reply(m, false, "".into());
        assert_eq!(d.body, "");
        assert_eq!(d.in_reply_to, "");
        assert_eq!(d.references, "");
    }

    #[test]
    fn a_forward_sits_between_the_fences() {
        let d = compose_forward(a_mail(), "2026-08-26 09:00".into());
        assert_eq!(d.to, "");
        assert_eq!(d.subject, "Fwd: Plans");
        assert_eq!(
            d.body,
            "\n\n---------- Forwarded message ----------\nFrom: Alice <alice@x>\n\
             Date: 2026-08-26 09:00\nSubject: Plans\n\nSee you at nine.\n\
             -------- End forwarded message --------\n"
        );
    }

    #[test]
    fn a_feed_entry_forwards_with_its_link() {
        let mut m = a_mail();
        m.source = "rss".into();
        m.link = "https://example.com/p".into();
        m.raw = String::new();
        m.html = "<p>Hello</p>".into();
        let d = compose_forward(m, "".into());
        assert!(d.body.contains("Link: https://example.com/p\n"));
        assert!(d.body.contains("\nHello\n"));
    }
}
