# gaze

**[Download for Android (APK)](https://github.com/isene/nomad/releases/download/apk/gaze.apk)** · [how to install](https://isene.org/nomad/#get)

The laptop browser's best parts on the phone, around Android's own WebView.

- **Start page:** a new tab lists the pages you visit most and the bookmarks you use most. It links to this help. A home page of your own goes in the settings. The start page was Aleksander's idea.
- **Tabs** that come back after a restart, each with the pages it came through. Only the tab you look at loads. Hold a tab in the list and drag it to move it.
- **Back** walks the pages of the tab, one at a time, to the first. One more press leaves gaze.
- **Hold a link** to open it in a new tab behind this one, to download it, or to copy its address. **Hold a picture** to download it.
- **Downloads** land in the phone's Downloads. A sound file or a film plays when you tap its link. *Download link* on a held link saves it. *Download page*, under *This page ›* in the menu, saves what the tab shows. A file a page makes itself, such as a recording or an export, is saved too.
- **Private tabs:** *New private tab* in the menu, or hold a link. Marked ⊘. A private tab is in no history, is not kept over a restart, and does not see the cookies of your other tabs. A link opened from one is private too. When the last one closes, their cookies, cache and site data go. If Android stops gaze first, they go at the next start. No login is filled or offered for saving unless you pick *Fill password*. The site and your network still see your address.
- **Tabs sent across:** the menu's *Send to laptop* opens the page in gaze on the laptop, and `:send` there opens it here.
- **Laptop tabs:** the menu lists the pages open in gaze on the laptop, with their groups; a tap opens one here. The laptop sees the tabs open here at `gaze://phone`.
- **Passwords:** the laptop's encrypted file, the same master password. Login pages are filled, and a new or changed password is offered for saving. *Passwords* in the menu lists every entry, also those with no site, such as a server or a door. Type to find one; a tap copies its password for 30 seconds.
- **Bookmarks** shared with the laptop; the address line suggests them first, then the pages you visit most.
- **Ad blocking** from Steven Black's hosts list, as on the laptop. The page you asked for is never blocked.
- **Dark pages:** each site is asked for its dark style, and a site with none is turned around. *Dark here*, under *This page ›* in the menu, flips it for one site.
- **Desktop sites:** *Desktop here*, under *This page ›*, gets a site's desktop page, 1024 pixels wide and shown whole. *Phone here* turns it back.
- **Ask Claude** hands the page, its title, address and text, to the Claude app. You ask there, on your own plan; no API key.
- **Pull down** at the top of a page to reload it. A map or a scrolling panel keeps its drag.
- **Share** from the menu sends the page to any app. Links from other apps open here, and links shared to gaze open too. An HTML file on the phone opens in gaze from a file manager such as pointer: open it in another app, or share it, and pick gaze.
- **Updates:** At start gaze asks once if a newer version is out, and offers "Update to x.y" when one is.

## Setup

1. Grant *All files access* from the settings screen.
2. Install the [ferry](https://github.com/isene/ferry) app; it brings the laptop's `gaze` folder to `Documents/gaze` (the default in the settings).
3. Install the Claude app to ask about pages.

Everything else is local: the history, the per-site dark and desktop choices, the ad list, the settings.
