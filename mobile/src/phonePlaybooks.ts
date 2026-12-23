import {AGENT_STEPS,agentStep, type AgentStep} from './phoneAgentPlan.ts';

// Authored for Arrow. Labels are navigation suggestions for the current version
// and locale to re-resolve, never coordinates or a grant to execute.
function book(name:string, subject:string, hint:string, ...route:[string, ...string[]]) {
  return Object.freeze({name, subject, hint, route:Object.freeze(route)});
}
const amazon=book('Amazon','product','Search from Home. Compare the brand and seller on sponsored listings before opening any item.','Home');
const apps=Object.freeze({
  // Music and video
  'com.google.android.youtube': book('YouTube','video or channel','Use the magnifier for a title. To browse followed channels, use Subscriptions and check the channel name before choosing a video.','Subscriptions'),
  'com.google.android.apps.youtube.music': book('YouTube Music','artist or song','Use the music search and filter by Songs or Artists yourself. For saved mixes, use Library then Playlists.','Library','Playlists'),
  'com.spotify.music': book('Spotify','artist or album','Select Search before entering an artist. To browse your own playlists instead, open Your Library and select Playlists.','Your Library','Playlists'),
  'com.netflix.mediaclient': book('Netflix','film or series','Choose a profile manually before searching. Browse the Films or TV Shows categories to distinguish a series from a movie.','TV Shows'),
  'com.amazon.avod.thirdpartyclient': book('Prime Video','movie','Choose a profile yourself. On the Movies page, check whether a listing is included or requires rental.','Movies'),
  'com.soundcloud.android': book('SoundCloud','track or artist','Search for a track, then check the uploader. To revisit saved sets, browse Library and Playlists.','Library','Playlists'),
  'tv.twitch.android.app': book('Twitch','stream or category','Search by channel name or browse categories. Check the live badge before opening a stream.','Browse','Categories'),
  'com.jio.media.jiobeats': book('JioSaavn','song or album','Open Search for a track title. In My Library, check the selected music language if albums are missing.','My Library'),
  'com.bandcamp.android': book('Bandcamp','artist or release','Use Discover for genre browsing. For a release, search its artist and check the label before opening the album.','Discover'),
  'com.shazam.android': book('Shazam','song title','Use the text search for a song. Browse Charts to see popular tracks without starting the microphone.','Charts'),

  // Browsers and reference
  'com.android.chrome': book('Chrome','web topic','Choose a new tab before a search. An address bar may require manual typing. Use the tab switcher to return to an existing page.','Switch tabs'),
  'org.mozilla.firefox': book('Firefox','web topic','For saved pages use the menu and Bookmarks. If Firefox only shows an address bar, enter the topic yourself.','Menu','Bookmarks'),
  'com.brave.browser': book('Brave','web topic','Use the tab overview to check the active tab group. Search only in a fresh tab, never in a page form.','Switch tabs'),
  'com.microsoft.emmx': book('Microsoft Edge','web topic','Use the Edge menu for Favorites. For a web search, use the browser search surface above the page.','Menu','Favorites'),
  'org.wikipedia': book('Wikipedia','article title','Choose the article language in Wikipedia Search. Use Explore for featured articles or Saved for reading lists.','Saved'),

  // Public places, directions and stays
  'com.google.android.apps.maps': book('Google Maps','public landmark','Search for a public place and check its city. Start directions yourself after confirming the destination.','Explore'),
  'com.waze': book('Waze','public destination','While parked, open Where to? and compare the city in the suggestions. Choose a route and start guidance manually.','Where to?'),
  'com.airbnb.android': book('Airbnb','city','Start in Explore and choose a city. Enter travel dates and guest counts manually in the stay selector.','Explore'),
  'com.booking': book('Booking.com','destination','Choose Stays before entering a destination. Check travel dates and cancellation terms in the app.','Stays'),
  'com.tripadvisor.tripadvisor': book('Tripadvisor','public attraction','Select the destination city, then browse Things to do. Check the location on the attraction page.','Things to do'),

  // Library and productivity
  'com.google.android.apps.photos': book('Google Photos','photo subject','Try a generic subject like mountains in Search. Go to Collections for albums and review photos privately.','Collections','Albums'),
  'com.google.android.gm': book('Gmail','mail subject','Use Search in mail outside the composer. Browse a category from the navigation drawer instead of typing into an email.','Open navigation drawer','Primary'),
  'com.google.android.calendar': book('Google Calendar','event topic','Use the calendar menu for Schedule view. Search only by a general topic and confirm the date yourself.','Open navigation drawer','Schedule'),
  'com.google.android.keep': book('Google Keep','note topic','Use Search your notes from the notes list. For older entries, check Archive in the drawer.','Open navigation drawer','Archive'),
  'com.google.android.apps.docs': book('Google Drive','file topic','Use Files for folder browsing or Search in Drive for a title. Check file ownership before opening a shared result.','Files','My Drive'),
  'com.microsoft.office.outlook': book('Outlook','email subject','Start from Mail, outside the message editor. Use Search to find a subject and verify the selected mailbox.','Mail'),
  'com.dropbox.android': book('Dropbox','file topic','Choose Files to browse folders. Check the workspace before using the magnifier to search.','Files'),
  'com.microsoft.skydrive': book('OneDrive','document title','Open Files to browse cloud folders. Check whether the personal or work account is active before searching.','Files'),
  'com.todoist': book('Todoist','task topic','Open Upcoming to browse dates. Use Search outside the quick-add editor to locate existing tasks.','Upcoming'),
  'notion.id': book('Notion','page topic','Check the workspace in Home. Use the workspace search to locate a page, keeping the page editor closed.','Home'),

  // Communications and social discovery
  'com.whatsapp': book('WhatsApp','public channel','Use Updates to find public channels. For a chat, use the search bar on the Chats tab and pick the recipient yourself.','Updates','Channels'),
  'org.telegram.messenger': book('Telegram','public channel','Return to the chat list and use the magnifier. Verify the exact public channel handle without joining it.','Search'),
  'com.instagram.android': book('Instagram','topic or public profile','Open the magnifier and use the search field above Explore. Check the handle before choosing a profile.','Search and explore'),
  'com.linkedin.android': book('LinkedIn','job title','Start in Jobs to search by title and edit the city manually. Review postings in the employer listing.','Jobs'),
  'com.facebook.katana': book('Facebook','public page','Find public pages from the top search. To browse communities instead, open Groups from the menu.','Menu','Groups'),
  'com.facebook.orca': book('Messenger','public channel','Return to Chats before using Search. Verify the conversation yourself and keep the message editor closed.','Chats'),
  'com.twitter.android': book('X','public topic','Open Explore before entering a public topic. Choose Top or Latest manually to change the sort.','Explore'),
  'com.reddit.frontpage': book('Reddit','community or topic','Search from Home to include every community. For a broader feed choose Popular instead of a subreddit.','Popular'),
  'com.pinterest': book('Pinterest','design topic','Search a topic for pins. To browse boards, open the profile and choose Boards.','Profile','Boards'),
  'com.discord': book('Discord','public community','Use Discover for public servers. Stay outside channel message editors and verify the server name yourself.','Discover'),
  'com.slack': book('Slack','channel topic','Use Search from the workspace home. Check the selected workspace before browsing results.','Home'),
  'com.zhiliaoapp.musically': book('TikTok','video topic','From Home use the magnifier to find videos. Check the creator name before opening a result.','Home'),

  // Catalogs, food and shopping
  'com.amazon.mShop.android.shopping': amazon,
  'in.amazon.mShop.android.shopping': amazon,
  'com.flipkart.android': book('Flipkart','product','Use Categories to narrow the catalog. Confirm the selected size and variant yourself when comparing results.','Categories'),
  'com.ebay.mobile': book('eBay','listing','Search for a product, then open Filters to inspect condition and listing format before choosing an item.','Filter'),
  'com.alibaba.aliexpresshd': book('AliExpress','product','Browse Categories for similar items. For search results compare the selected variant and delivery estimate manually.','Categories'),
  'com.etsy.android': book('Etsy','item or shop','Choose the Etsy search field for an item. Browse Favorites to return to a saved shop.','Favorites'),
  'in.swiggy.android': book('Swiggy','dish or restaurant','Select Food for restaurants rather than Instamart. Check the delivery area manually before searching for a dish.','Food'),
  'com.application.zomato': book('Zomato','dish or cuisine','Select Dining for venues or Delivery for menus. Confirm the location and the restaurant branch yourself.','Dining'),
  'com.ubercab.eats': book('Uber Eats','restaurant or cuisine','Browse restaurant categories from the lower navigation bar. Check the active city before searching a cuisine.','Browse'),
  'com.dd.doordash': book('DoorDash','restaurant','Start in Restaurants for menus. Check pickup or delivery and the store branch yourself before selecting an item.','Restaurants'),
});
export const playbookPackages:readonly string[]=Object.freeze(Object.keys(apps));
export function playbookFor(packageName:string) {
  return typeof packageName==='string' && Object.hasOwn(apps,packageName) ? apps[packageName as keyof typeof apps] : null;
}
export function navigationDraft(packageName:string):readonly AgentStep[]|null {
  const app=playbookFor(packageName);
  if(!app)return null;
  const steps:AgentStep[]=[];
  for(const label of app.route){
    const step=agentStep({verb:'tap',label,text:''});
    if(!step)return null;
    steps.push(step);
  }
  return Object.freeze(steps);
}
export type Shortcut = 'search' | 'search-scroll';
export function readShortcut(raw:string|null):Shortcut|null {
  return raw==='v1:search'?'search':raw==='v1:search-scroll'?'search-scroll':null;
}
export function shortcutFrom(steps:readonly AgentStep[]):Shortcut|null {
  if(steps.length!==1&&steps.length!==2)return null;
  if(agentStep(steps[0])?.verb!=='type')return null;
  if(steps.length===1)return 'search';
  return agentStep(steps[1])?.verb==='forward'?'search-scroll':null;
}
export function previewShortcut(packageName:string, shape:Shortcut, value:string):readonly AgentStep[]|null {
  if(!playbookFor(packageName)||(shape!=='search'&&shape!=='search-scroll'))return null;
  // Deliberately stricter than generic manual entry: no links, identities,
  // credentials, account/payment language, or digit-bearing identifiers.
  const query=value.trim().normalize('NFKC');
  if(!/^[\p{L}\p{M} &'()-]+$/u.test(query)||
    /\b(?:login|account|auth|password|passcode|pin|otp|token|secret|credential|credentials|verification|bank|payment|code|email|phone)\b|पासवर्ड|ओटीपी|भुगतान/iu.test(query))return null;
  const step=agentStep({verb:'type',label:'Search',text:query});
  if(!step)return null;
  const scroll=agentStep({verb:'forward',label:'',text:''})!;
  return Object.freeze(shape==='search'?[step]:[step,scroll]);
}

// Browse the app's own destination before scrolling its visible list.
// Always starts as a guide, with fresh checks for each transition.
export function browseDraft(pkg:string):readonly AgentStep[]|null {
  const route=navigationDraft(pkg);
  const scroll=agentStep({verb:'forward',label:'',text:''});
  if(!route || !scroll || route.length>=AGENT_STEPS)return null;
  return Object.freeze([...route,scroll]);
}

// Provider suggestions supply a public search topic, never a URI, package, coordinates,
// or destination identifier. The native controller resolves the package and pins it a second
// time when consuming the short-lived review. No precise location permission is requested.
export const publicSearchProviders = Object.freeze({
  maps_search: Object.freeze({label:'Google Maps search', pkg:'com.google.android.apps.maps',
    effect:'Open Maps with these exact words. Maps may send the search to Google. Arrow does not read your location or start navigation.'}),
  spotify_search: Object.freeze({label:'Spotify search', pkg:'com.spotify.music',
    effect:'Open Spotify with these exact words. Spotify may save the search. Arrow does not start playback or change your library.'}),
});
export type PublicSearchKind = keyof typeof publicSearchProviders;
export function publicSearchKind(value:unknown):value is PublicSearchKind {
  return value==='maps_search'||value==='spotify_search';
}
export function publicSearchWords(value:unknown):value is string {
  return typeof value==='string' && value.trim()===value && value.length>0 && value.length<=80 &&
    /^[\p{L}\p{M}][\p{L}\p{M} '&()\-]*$/u.test(value) &&
    !/(?:^| )(?:and|aur|और) (?:then |फिर )?(?:open|send|post|share|buy|pay|delete|call|install|message|भेजो|खोलो|हटाओ|कॉल)(?: |$)/iu.test(value) &&
    !/\b(?:passcode|password|pin|otp|cvv|token|secret|credential|login|bank|payment|email|phone|home address|work address)\b|पासवर्ड|ओटीपी|भुगतान/iu.test(value);
}
