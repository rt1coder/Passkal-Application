"use strict";
(function() {
  var ua = navigator.userAgent || "";
  var touchMac = /Macintosh/.test(ua) && navigator.maxTouchPoints > 1;
  var apple = /iPhone|iPad|iPod/.test(ua) || touchMac;
  var other = /CriOS|FxiOS|EdgiOS|OPiOS|Android|SamsungBrowser|YaBrowser|DuckDuckGo|GSA\//.test(ua);
  var webkit = /AppleWebKit/.test(ua) && /Safari\//.test(ua) && /Version\//.test(ua);
  var vendor = navigator.vendor === "Apple Computer, Inc.";
  var standalone = window.navigator.standalone === true || window.matchMedia && window.matchMedia("(display-mode: standalone)").matches;
  var ok = apple && !other && vendor && (webkit || standalone) && typeof window.navigator.standalone === "boolean";
  if (!ok && !window.PK_DEV) {
    location.replace("/download/");
    throw new Error("ios_only");
  }
})();
var PK = window.PK = {};
PK.API = (document.querySelector('meta[name="pk-api"]') || {}).content || "https://passkal-pwa.passkalapp.workers.dev";
PK.standalone = window.navigator.standalone === true || window.matchMedia && window.matchMedia("(display-mode: standalone)").matches;
PK.lang = function() {
  var s = localStorage.getItem("pk_lang");
  if (s === "ar" || s === "en") return s;
  return /^ar/i.test(navigator.language || "") ? "ar" : "ar";
}();
PK.TX = { ar: { edit: "تعديل", notifDenied: "الإشعارات مرفوضة. فعّلها من إعدادات الآيفون > الإشعارات > Passkal.", roomApprove: "إصعاد", roomDown: "إنزاله من المايك", roomEndBody: "ستنتهي الغرفة عند الجميع.", roomFull: "الغرفة ممتلئة", roomGoDown: "النزول من المايك", roomKick1: "طرد لمدة ساعة", roomKick24: "طرد لمدة 24 ساعة", roomKicked: "تم طردك من الغرفة", roomMute: "كتم المايك", roomMutedByHost: "المضيف كتم مايكك", roomPass: "رمز الغرفة", roomPassBlocked: "محاولات كثيرة. حاول بعد قليل.", roomPassWrong: "رمز خاطئ. باقي %d محاولات.", roomSeatLocked: "قفل المقعد", roomSeatOpen: "فتح المقعد", roomTitle: "عنوان الغرفة (اختياري)", roomUnmute: "إلغاء كتم المايك", roomUnmuted: "يمكنك التحدث الآن", roomYouSpeak: "صعدت إلى المايك. اضغط زر المايك لتتحدث.", ytBad: "رابط يوتيوب غير صالح", ytHide: "إخفاء", ytTap: "اضغط للمشاهدة", ytTitle: "عنوان المقطع (اختياري)", roomP0: "مرحبا صعدوني! 🙋", roomP1: "خلونا نحچي!", roomP2: "أريد أن أتحدث 🎙", roomP3: "صوتك غير واضح", roomP4: "أحسنت 👏", roomP5: "شكراً للجميع ❤️", app: "Passkal", welcome: "قنواتك وغرفك بمكان واحد", create: "إنشاء حساب", signin: "لدي مفتاح", first: "الاسم الأول", last: "الاسم الأخير (اختياري)", next: "التالي", back: "رجوع", keyTitle: "احفظ مفتاحك", keyBody: "هذا المفتاح يظهر مرة واحدة فقط، وهو الطريقة الوحيدة للدخول إلى حسابك. إذا ضاع فلا يستطيع أحد استرجاعه، ولا حتى فريق Passkal.", copy: "نسخ", copied: "تم النسخ", saved: "حفظته، متابعة", keyField: "الصق مفتاحك هنا", enter: "دخول", chats: "القنوات", search: "بحث", searchHint: "ابحث عن قناة أو @معرّف", global: "قنوات على Passkal", empty: "لا توجد قنوات بعد. ابحث أو أنشئ قناتك.", noRes: "لا نتائج", newCh: "قناة جديدة", chTitle: "اسم القناة", chAbout: "الوصف (اختياري)", chUser: "المعرّف العام (5-15 حرفاً)", publicCh: "قناة عامة", privateCh: "قناة خاصة", createCh: "إنشاء", subs: "مشترك", join: "انضمام", leave: "مغادرة القناة", mute: "كتم", unmute: "إلغاء الكتم", message: "رسالة", today: "اليوم", yesterday: "أمس", edited: "معدّلة", views: "مشاهدة", loadMore: "عرض الأقدم", del: "حذف", cancel: "إلغاء", ok: "حسناً", select: "تحديد", delMany: "حذف %d رسائل؟", delOne: "حذف الرسالة؟", delBody: "ستُحذف عند الجميع.", deleted: "تم الحذف", info: "معلومات القناة", link: "الرابط", members: "المشتركون", banned: "المطرودون", settings: "الإعدادات", profile: "الملف الشخصي", name: "الاسم", photo: "تغيير الصورة", pid: "المعرّف", theme: "المظهر", dark: "داكن", light: "فاتح", system: "حسب الجهاز", color: "اللون", language: "اللغة", lockRow: "2F key: قفل التطبيق", lockOn: "مفعّل. اضغط لتغيير الرمز", lockOff: "غير مفعّل", notif: "الإشعارات", notifOn: "مفعّلة", notifOff: "غير مفعّلة", notifNeedApp: "أضف Passkal إلى الشاشة الرئيسية أولاً حتى تصلك الإشعارات.", logout: "تسجيل الخروج", delAcc: "حذف الحساب", delAccBody: "سيُحذف حسابك وقنواتك ومنشوراتك نهائياً.", lockEnter: "أدخل رمزك", lockWrong: "رمز خاطئ. باقي %d محاولات.", lockBlocked: "محاولات كثيرة. حاول الساعة %s.", lockNew: "اختر رمزاً جديداً", lockRepeat: "أعد إدخال الرمز", lockCurrent: "أدخل رمزك الحالي", lockMismatch: "الرمزان غير متطابقين.", lockSaved: "تم تفعيل 2F key.", lockWarn: "إذا نسيت هذا الرمز فلا يمكن لأحد استرجاعه. بعد تفعيله لا يمكن إيقافه، فقط تغييره.", net: "لا يوجد اتصال. تحقق من الإنترنت.", generic: "حدث خطأ ما. حاول مرة أخرى.", busy: "محاولات كثيرة. انتظر قليلاً.", maintTitle: "الميزة حالياً بوضع صيانة", maintBody: "يرجى الانتظار، سنعود قريباً.", retry: "إعادة المحاولة", install: "أضف Passkal إلى الشاشة الرئيسية: اضغط زر المشاركة ثم «إضافة إلى الشاشة الرئيسية».", later: "لاحقاً", voiceRoom: "لا يمكنك تسجيل رسالة صوتية وأنت على المايك داخل غرفة.", voiceLimit: "الحد الأقصى 3 دقائق.", voiceShort: "الرسالة قصيرة جداً.", micDenied: "اسمح بالميكروفون من إعدادات Safari.", video: "فيديو", photoBtn: "صورة", videoBig: "الفيديو أكبر من 300 MB.", videoLong: "الحد الأقصى 20 دقيقة.", uploading: "جارٍ الرفع", waiting: "بالانتظار", storageFull: "مساحة الفيديو ممتلئة حالياً.", room: "غرفة القناة", live: "مباشر", startRoom: "بدء غرفة", leaveRoom: "مغادرة", endRoom: "إنهاء", speak: "اطلب المايك", connecting: "جارٍ الاتصال…", listeners: "المستمعون", you: "أنت", ytPaste: "الصق رابط يوتيوب", ytPlay: "تشغيل للجميع", ytStop: "إيقاف", banned2: "تم طردك من هذه القناة", removedCh: "هذه القناة محذوفة", deviceLimit: "أنشأ هذا الجهاز الحد الأقصى من الحسابات (2).", usernameTaken: "المعرّف غير متاح", badName: "الاسم غير صالح", chLimit: "وصلت للحد الأقصى من القنوات (10).", photoDay: "وصلت للحد اليومي للصور (20).", reaction: "تفاعل", accounts: "الحسابات", addAccount: "إضافة حساب", unofficial: "حدث خطأ ما. حدّث الصفحة.", privacy: "سياسة الخصوصية", terms: "شروط الاستخدام", saveName: "حفظ", copyLink: "نسخ الرابط", hand: "رفع اليد", handDown: "إنزال اليد", seatsFull: "المقاعد ممتلئة", roomEnded: "انتهت الغرفة", recording: "جارٍ التسجيل", pause: "إيقاف مؤقت", resume: "استئناف", send: "إرسال" }, en: { edit: "Edit", notifDenied: "Notifications are blocked. Turn them on in iPhone Settings > Notifications > Passkal.", roomApprove: "Bring up", roomDown: "Move to listeners", roomEndBody: "The room ends for everyone.", roomFull: "The room is full", roomGoDown: "Leave the mic", roomKick1: "Remove for 1 hour", roomKick24: "Remove for 24 hours", roomKicked: "You were removed from the room", roomMute: "Mute mic", roomMutedByHost: "The host muted your mic", roomPass: "Room code", roomPassBlocked: "Too many tries. Try again later.", roomPassWrong: "Wrong code. %d tries left.", roomSeatLocked: "Lock seat", roomSeatOpen: "Open seat", roomTitle: "Room title (optional)", roomUnmute: "Unmute mic", roomUnmuted: "You can talk now", roomYouSpeak: "You're on the mic. Tap the mic button to talk.", ytBad: "Invalid YouTube link", ytHide: "Hide", ytTap: "Tap to watch", ytTitle: "Title (optional)", roomP0: "Hi, bring me up! 🙋", roomP1: "Let's talk!", roomP2: "I want to speak 🎙", roomP3: "Your voice isn't clear", roomP4: "Well said 👏", roomP5: "Thanks everyone ❤️", app: "Passkal", welcome: "Your channels and rooms in one place", create: "Create account", signin: "I have a key", first: "First name", last: "Last name (optional)", next: "Next", back: "Back", keyTitle: "Save your key", keyBody: "This key is shown only once and it's the only way into your account. If you lose it, nobody can get it back, not even the Passkal team.", copy: "Copy", copied: "Copied", saved: "I saved it, continue", keyField: "Paste your key here", enter: "Sign in", chats: "Channels", search: "Search", searchHint: "Search a channel or @username", global: "Channels on Passkal", empty: "No channels yet. Search or create your own.", noRes: "No results", newCh: "New channel", chTitle: "Channel name", chAbout: "Description (optional)", chUser: "Public username (5-15 characters)", publicCh: "Public channel", privateCh: "Private channel", createCh: "Create", subs: "subscribers", join: "Join", leave: "Leave channel", mute: "Mute", unmute: "Unmute", message: "Message", today: "Today", yesterday: "Yesterday", edited: "edited", views: "views", loadMore: "Show older", del: "Delete", cancel: "Cancel", ok: "OK", select: "Select", delMany: "Delete %d messages?", delOne: "Delete this message?", delBody: "It will be deleted for everyone.", deleted: "Deleted", info: "Channel info", link: "Link", members: "Subscribers", banned: "Removed", settings: "Settings", profile: "Profile", name: "Name", photo: "Change photo", pid: "ID", theme: "Appearance", dark: "Dark", light: "Light", system: "Device", color: "Colour", language: "Language", lockRow: "2F key: app lock", lockOn: "On. Tap to change the code", lockOff: "Off", notif: "Notifications", notifOn: "On", notifOff: "Off", notifNeedApp: "Add Passkal to your Home Screen first to get notifications.", logout: "Log out", delAcc: "Delete account", delAccBody: "Your account, channels and posts will be deleted for good.", lockEnter: "Enter your code", lockWrong: "Wrong code. %d tries left.", lockBlocked: "Too many tries. Try again at %s.", lockNew: "Choose a new code", lockRepeat: "Enter the code again", lockCurrent: "Enter your current code", lockMismatch: "The codes don't match.", lockSaved: "2F key is on.", lockWarn: "If you forget this code nobody can recover it. Once it's on it can't be turned off, only changed.", net: "No connection. Check the internet.", generic: "Something went wrong. Try again.", busy: "Too many tries. Wait a moment.", maintTitle: "This is under maintenance", maintBody: "Please wait, we'll be back soon.", retry: "Try again", install: "Add Passkal to your Home Screen: tap Share, then “Add to Home Screen”.", later: "Later", voiceRoom: "You can't record a voice message while you're on the mic in a room.", voiceLimit: "3 minutes at most.", voiceShort: "Too short.", micDenied: "Allow the microphone in Safari settings.", video: "Video", photoBtn: "Photo", videoBig: "The video is over 300 MB.", videoLong: "20 minutes at most.", uploading: "Uploading", waiting: "Waiting", storageFull: "Video storage is full right now.", room: "Channel room", live: "Live", startRoom: "Start a room", leaveRoom: "Leave", endRoom: "End", speak: "Ask to speak", connecting: "Connecting…", listeners: "Listeners", you: "You", ytPaste: "Paste a YouTube link", ytPlay: "Play for everyone", ytStop: "Stop", banned2: "You were removed from this channel", removedCh: "This channel was deleted", deviceLimit: "This device already made the most accounts it can (2).", usernameTaken: "Username not available", badName: "Invalid name", chLimit: "You reached the channel limit (10).", photoDay: "Daily photo limit reached (20).", reaction: "Reaction", accounts: "Accounts", addAccount: "Add account", unofficial: "Something went wrong. Reload the page.", privacy: "Privacy policy", terms: "Terms of use", saveName: "Save", copyLink: "Copy link", hand: "Raise hand", handDown: "Lower hand", seatsFull: "Seats are full", roomEnded: "The room ended", recording: "Recording", pause: "Pause", resume: "Resume", send: "Send" } };
PK.t = function(k) {
  var d = PK.TX[PK.lang] || PK.TX.ar;
  return d[k] != null ? d[k] : PK.TX.en[k] != null ? PK.TX.en[k] : k;
};
PK.f = function(k) {
  var s = PK.t(k);
  for (var i = 1; i < arguments.length; i++) s = s.replace(/%[ds]/, String(arguments[i]));
  return s;
};
PK.ICON = { back: "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z", search: "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0 0 16 9.5 6.5 6.5 0 1 0 9.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z", close: "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z", more: "M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z", send: "M2.01 21L23 12 2.01 3 2 10l15 2-15 2z", mic: "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z", micOff: "M19 11h-1.7c0 .74-.16 1.43-.43 2.05l1.23 1.23c.56-.98.9-2.09.9-3.28zm-4.02.17c0-.06.02-.11.02-.17V5c0-1.66-1.34-3-3-3S9 3.34 9 5v.18l5.98 5.99zM4.27 3L3 4.27l6.01 6.01V11c0 1.66 1.33 3 2.99 3 .22 0 .44-.03.65-.08l1.66 1.66c-.71.33-1.5.52-2.31.52-2.76 0-5.3-2.1-5.3-5.1H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c.91-.13 1.77-.45 2.54-.9L19.73 21 21 19.73 4.27 3z", photo: "M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z", video: "M17 10.5V7c0-.55-.45-1-1-1H4c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h12c.55 0 1-.45 1-1v-3.5l4 4v-11l-4 4z", play: "M8 5v14l11-7z", pause: "M6 19h4V5H6v14zm8-14v14h4V5h-4z", del: "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z", copy: "M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z", check: "M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z", lock: "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zM9 6c0-1.66 1.34-3 3-3s3 1.34 3 3v2H9V6z", edit: "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a.996.996 0 0 0 0-1.41l-2.34-2.34a.996.996 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z", gear: "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.488.488 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.484.484 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z", plus: "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z", call: "M20.01 15.38c-1.23 0-2.42-.2-3.53-.56-.35-.12-.74-.03-1.01.24l-1.57 1.97c-2.83-1.35-5.48-3.9-6.89-6.83l1.95-1.66c.27-.28.35-.67.24-1.02-.37-1.11-.56-2.3-.56-3.53 0-.54-.45-.99-.99-.99H4.19C3.65 3 3 3.24 3 3.99 3 13.28 10.73 21 20.01 21c.71 0 .99-.63.99-1.18v-3.45c0-.54-.45-.99-.99-.99z", eye: "M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z", share: "M16 5l-1.42 1.42-1.59-1.59V16h-1.98V4.83L9.42 6.42 8 5l4-4 4 4zm4 5v11c0 1.1-.9 2-2 2H6a2 2 0 0 1-2-2V10c0-1.11.89-2 2-2h3v2H6v11h12V10h-3V8h3a2 2 0 0 1 2 2z", bell: "M12 22c1.1 0 2-.9 2-2h-4c0 1.1.89 2 2 2zm6-6v-5c0-3.07-1.64-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.63 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z", person: "M12 12c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4z", logout: "M17 7l-1.41 1.41L18.17 11H8v2h10.17l-2.58 2.58L17 17l5-5zM4 5h8V3H4c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h8v-2H4V5z", globe: "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm6.93 6h-2.95a15.65 15.65 0 0 0-1.38-3.56A8.03 8.03 0 0 1 18.93 8zM12 4.04c.83 1.2 1.48 2.53 1.91 3.96h-3.82c.43-1.43 1.08-2.76 1.91-3.96zM4.26 14C4.1 13.36 4 12.69 4 12s.1-1.36.26-2h3.38c-.08.66-.14 1.32-.14 2s.06 1.34.14 2H4.26zm.82 2h2.95c.32 1.25.78 2.45 1.38 3.56A7.99 7.99 0 0 1 5.08 16zm2.95-8H5.08a7.99 7.99 0 0 1 4.33-3.56A15.65 15.65 0 0 0 8.03 8zM12 19.96c-.83-1.2-1.48-2.53-1.91-3.96h3.82c-.43 1.43-1.08 2.76-1.91 3.96zM14.34 14H9.66c-.09-.66-.16-1.32-.16-2s.07-1.35.16-2h4.68c.09.65.16 1.32.16 2s-.07 1.34-.16 2zm.25 5.56c.6-1.11 1.06-2.31 1.38-3.56h2.95a8.03 8.03 0 0 1-4.33 3.56zM16.36 14c.08-.66.14-1.32.14-2s-.06-1.34-.14-2h3.38c.16.64.26 1.31.26 2s-.1 1.36-.26 2h-3.38z", palette: "M12 3a9 9 0 0 0 0 18c.83 0 1.5-.67 1.5-1.5 0-.39-.15-.74-.39-1.01-.23-.26-.38-.61-.38-.99 0-.83.67-1.5 1.5-1.5H16c2.76 0 5-2.24 5-5 0-4.42-4.03-8-9-8zm-5.5 9c-.83 0-1.5-.67-1.5-1.5S5.67 9 6.5 9 8 9.67 8 10.5 7.33 12 6.5 12zm3-4C8.67 8 8 7.33 8 6.5S8.67 5 9.5 5s1.5.67 1.5 1.5S10.33 8 9.5 8zm5 0c-.83 0-1.5-.67-1.5-1.5S13.67 5 14.5 5s1.5.67 1.5 1.5S15.33 8 14.5 8zm3 4c-.83 0-1.5-.67-1.5-1.5S16.67 9 17.5 9s1.5.67 1.5 1.5-.67 1.5-1.5 1.5z", hand: "M21 7c0-1.38-1.12-2.5-2.5-2.5-.17 0-.34.02-.5.05V4c0-1.38-1.12-2.5-2.5-2.5-.23 0-.46.03-.67.09C14.46.66 13.56 0 12.5 0c-1.23 0-2.25.89-2.46 2.06C9.87 2.02 9.69 2 9.5 2 8.12 2 7 3.12 7 4.5v5.89c-.34-.31-.76-.54-1.22-.66L5.01 9.5c-.83-.23-1.7.09-2.19.83-.38.57-.4 1.31-.15 1.95l2.56 6.43C6.49 21.91 9.57 24 13 24h1c4.42 0 8-3.58 8-8V7z", yt: "M23.5 6.19a3.02 3.02 0 0 0-2.12-2.14C19.5 3.55 12 3.55 12 3.55s-7.5 0-9.38.5A3.02 3.02 0 0 0 .5 6.19C0 8.07 0 12 0 12s0 3.93.5 5.81a3.02 3.02 0 0 0 2.12 2.14c1.88.5 9.38.5 9.38.5s7.5 0 9.38-.5a3.02 3.02 0 0 0 2.12-2.14C24 15.93 24 12 24 12s0-3.93-.5-5.81zM9.55 15.57V8.43L15.82 12l-6.27 3.57z" };
PK.h = function(tag, attrs) {
  var e = document.createElement(tag);
  if (attrs) Object.keys(attrs).forEach(function(k) {
    var v = attrs[k];
    if (v == null || v === false) return;
    if (k === "class") e.className = v;
    else if (k === "text") e.textContent = v;
    else if (k === "style") e.setAttribute("style", v);
    else if (k === "value") e.value = v;
    else if (k.slice(0, 2) === "on" && typeof v === "function") e.addEventListener(k.slice(2), v);
    else if (k in e && typeof v !== "string") e[k] = v;
    else e.setAttribute(k, v === true ? "" : String(v));
  });
  for (var i = 2; i < arguments.length; i++) PK.add(e, arguments[i]);
  return e;
};
PK.add = function(e, k) {
  if (k == null || k === false) return;
  if (Array.isArray(k)) {
    k.forEach(function(x) {
      PK.add(e, x);
    });
    return;
  }
  e.appendChild(k instanceof Node ? k : document.createTextNode(String(k)));
};
PK.svg = function(name, cls) {
  var ns = "http://www.w3.org/2000/svg";
  var s = document.createElementNS(ns, "svg");
  s.setAttribute("viewBox", "0 0 24 24");
  if (cls) s.setAttribute("class", cls);
  var p = document.createElementNS(ns, "path");
  p.setAttribute("d", PK.ICON[name] || name);
  s.appendChild(p);
  return s;
};
PK.ib = function(icon, label, fn, cls) {
  return PK.h("button", { class: "ib " + (cls || ""), "aria-label": label || "", onclick: function(ev) {
    ev.stopPropagation();
    fn(ev);
  } }, PK.svg(icon));
};
PK.clear = function(e) {
  while (e && e.firstChild) e.removeChild(e.firstChild);
  return e;
};
PK.noteTimer = 0;
PK.note = function(text, err) {
  var n = document.getElementById("note") || document.body.appendChild(PK.h("div", { id: "note", class: "note" }));
  n.textContent = text;
  n.className = "note" + (err ? " err" : "");
  requestAnimationFrame(function() {
    n.classList.add("on");
  });
  clearTimeout(PK.noteTimer);
  PK.noteTimer = setTimeout(function() {
    n.classList.remove("on");
  }, err ? 3600 : 2400);
};
PK.sheet = function(build) {
  var bg = PK.h("div", { class: "sheet-bg" });
  var sh = PK.h("div", { class: "sheet" }, PK.h("div", { class: "handle" }));
  var closed = false, after = null;
  function close() {
    if (closed) return;
    closed = true;
    if (typeof after === "function") after();
    bg.classList.remove("on");
    sh.classList.remove("on");
    setTimeout(function() {
      bg.remove();
      sh.remove();
    }, 320);
  }
  bg.addEventListener("click", close);
  var y0 = 0, dy = 0;
  sh.addEventListener("touchstart", function(e) {
    if (sh.scrollTop <= 0) y0 = e.touches[0].clientY;
    else y0 = -1;
  }, { passive: true });
  sh.addEventListener("touchmove", function(e) {
    if (y0 < 0) return;
    dy = Math.max(0, e.touches[0].clientY - y0);
    if (dy > 0) sh.style.transform = "translateY(" + dy + "px)";
  }, { passive: true });
  sh.addEventListener("touchend", function() {
    if (y0 < 0) return;
    sh.style.transform = "";
    if (dy > 110) close();
    dy = 0;
  });
  after = build(sh, close);
  document.body.appendChild(bg);
  document.body.appendChild(sh);
  requestAnimationFrame(function() {
    bg.classList.add("on");
    sh.classList.add("on");
  });
  return close;
};
PK.actions = function(title, list) {
  return PK.sheet(function(sh, close) {
    if (title) sh.appendChild(PK.h("h3", { text: title }));
    var c = PK.h("div", { class: "card" });
    list.forEach(function(a) {
      c.appendChild(PK.h("div", { class: "item" + (a.red ? " red" : ""), onclick: function() {
        close();
        a.fn();
      } }, a.icon ? PK.svg(a.icon) : null, PK.h("div", { class: "grow", text: a.label })));
    });
    sh.appendChild(c);
  });
};
PK.confirm = function(title, body, yes, red) {
  return new Promise(function(res) {
    var answered = false;
    PK.sheet(function(sh, close) {
      sh.appendChild(PK.h("h3", { text: title }));
      if (body) sh.appendChild(PK.h("p", { style: "margin:0 20px 14px;color:var(--text-2)", text: body }));
      var row = PK.h("div", { style: "display:flex;gap:10px;padding:6px 20px" });
      row.appendChild(PK.h("button", { class: "btn tonal", style: "flex:1", text: PK.t("cancel"), onclick: function() {
        answered = true;
        close();
        res(false);
      } }));
      row.appendChild(PK.h("button", { class: "btn", style: "flex:1" + (red ? ";background:var(--danger);color:#fff" : ""), text: yes || PK.t("ok"), onclick: function() {
        answered = true;
        close();
        res(true);
      } }));
      sh.appendChild(row);
      return function() {
        if (!answered) res(false);
      };
    });
  });
};
PK.colors = ["#E57373", "#F06292", "#BA68C8", "#9575CD", "#7986CB", "#64B5F6", "#4DD0E1", "#4DB6AC", "#81C784", "#FFB74D", "#FF8A65", "#A1887F"];
PK.avatar = function(title, cls) {
  var s = String(title || "?").trim();
  var n = 0;
  for (var i = 0; i < s.length; i++) n = n * 31 + s.charCodeAt(i) >>> 0;
  var letters = s.split(/\s+/).filter(Boolean).slice(0, 2).map(function(w) {
    return Array.from(w)[0];
  }).join("").toUpperCase();
  return PK.h("div", { class: "av " + (cls || ""), style: "background:" + PK.colors[n % PK.colors.length] }, letters || "?");
};
PK.gold = function() {
  var ns = "http://www.w3.org/2000/svg";
  var s = document.createElementNS(ns, "svg");
  s.setAttribute("viewBox", "0 0 24 24");
  s.setAttribute("class", "gold");
  var p = document.createElementNS(ns, "path");
  p.setAttribute("fill", "#F5B301");
  p.setAttribute("d", "M12 1l2.4 2.1 3.1-.6 1 3 3 1-.6 3.1L23 12l-2.1 2.4.6 3.1-3 1-1 3-3.1-.6L12 23l-2.4-2.1-3.1.6-1-3-3-1 .6-3.1L1 12l2.1-2.4-.6-3.1 3-1 1-3 3.1.6z");
  s.appendChild(p);
  var c = document.createElementNS(ns, "path");
  c.setAttribute("fill", "#fff");
  c.setAttribute("d", "M10.2 15.6l-3.3-3.3 1.4-1.4 1.9 1.9 5.2-5.2 1.4 1.4z");
  s.appendChild(c);
  return s;
};
PK.fmtTime = function(sec) {
  var d = new Date(sec * 1e3);
  return d.toLocaleTimeString(PK.lang === "ar" ? "ar-IQ" : "en-GB", { hour: "2-digit", minute: "2-digit" });
};
PK.fmtDay = function(sec) {
  var d = new Date(sec * 1e3), n = new Date();
  var a = new Date(d.getFullYear(), d.getMonth(), d.getDate()), b = new Date(n.getFullYear(), n.getMonth(), n.getDate());
  var diff = Math.round((b - a) / 864e5);
  if (diff === 0) return PK.t("today");
  if (diff === 1) return PK.t("yesterday");
  return d.toLocaleDateString(PK.lang === "ar" ? "ar-IQ" : "en-GB", { day: "numeric", month: "long", year: d.getFullYear() === n.getFullYear() ? void 0 : "numeric" });
};
PK.mmss = function(s) {
  s = Math.max(0, Math.round(s));
  return Math.floor(s / 60) + ":" + String(s % 60).padStart(2, "0");
};
PK.mb = function(n) {
  return (n / 1048576).toFixed(1) + " MB";
};
PK.count = function(n) {
  return n >= 1e6 ? (n / 1e6).toFixed(1) + "M" : n >= 1e3 ? (n / 1e3).toFixed(1) + "K" : String(n);
};
PK.uuid = function() {
  return crypto.randomUUID ? crypto.randomUUID() : "10000000-1000-4000-8000-100000000000".replace(/[018]/g, function(c) {
    return (c ^ crypto.getRandomValues(new Uint8Array(1))[0] & 15 >> c / 4).toString(16);
  });
};
PK.hex = function(b) {
  return Array.from(b).map(function(x) {
    return x.toString(16).padStart(2, "0");
  }).join("");
};
PK.b64u = function(bytes) {
  var s = "";
  bytes.forEach(function(x) {
    s += String.fromCharCode(x);
  });
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};
PK.unb64u = function(s) {
  var t = s.replace(/-/g, "+").replace(/_/g, "/");
  while (t.length % 4) t += "=";
  return Uint8Array.from(atob(t), function(c) {
    return c.charCodeAt(0);
  });
};
PK.idb = function() {
  if (PK._db) return PK._db;
  PK._db = new Promise(function(res, rej) {
    var r = indexedDB.open("passkal", 1);
    r.onupgradeneeded = function() {
      r.result.createObjectStore("kv");
    };
    r.onsuccess = function() {
      res(r.result);
    };
    r.onerror = function() {
      rej(r.error);
    };
  });
  return PK._db;
};
PK.kvGet = function(k) {
  return PK.idb().then(function(db) {
    return new Promise(function(res) {
      var q = db.transaction("kv").objectStore("kv").get(k);
      q.onsuccess = function() {
        res(q.result);
      };
      q.onerror = function() {
        res(void 0);
      };
    });
  }).catch(function() {
    return void 0;
  });
};
PK.kvSet = function(k, v) {
  return PK.idb().then(function(db) {
    return new Promise(function(res) {
      var tx = db.transaction("kv", "readwrite");
      if (v === void 0) tx.objectStore("kv").delete(k);
      else tx.objectStore("kv").put(v, k);
      tx.oncomplete = function() {
        res();
      };
      tx.onerror = function() {
        res();
      };
    });
  }).catch(function() {
  });
};
PK.vaultKey = function() {
  return PK.kvGet("vault").then(function(k) {
    if (k) return k;
    return crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]).then(function(nk) {
      return PK.kvSet("vault", nk).then(function() {
        return nk;
      });
    });
  });
};
PK.seal = function(text) {
  return PK.vaultKey().then(function(k) {
    var iv = crypto.getRandomValues(new Uint8Array(12));
    return crypto.subtle.encrypt({ name: "AES-GCM", iv }, k, new TextEncoder().encode(text)).then(function(ct) {
      return PK.b64u(iv) + "." + PK.b64u(new Uint8Array(ct));
    });
  });
};
PK.unseal = function(s) {
  if (!s) return Promise.resolve(null);
  var p = s.split(".");
  return PK.vaultKey().then(function(k) {
    return crypto.subtle.decrypt({ name: "AES-GCM", iv: PK.unb64u(p[0]) }, k, PK.unb64u(p[1])).then(function(b) {
      return new TextDecoder().decode(b);
    });
  }).catch(function() {
    return null;
  });
};
PK.device = function() {
  var d = localStorage.getItem("pk_dev");
  if (!/^[0-9a-f]{64}$/.test(d || "")) {
    d = PK.hex(crypto.getRandomValues(new Uint8Array(32)));
    localStorage.setItem("pk_dev", d);
    PK.kvSet("dev", d);
  }
  return d;
};
PK.restoreDevice = function() {
  return PK.kvGet("dev").then(function(d) {
    var l = localStorage.getItem("pk_dev");
    if (/^[0-9a-f]{64}$/.test(d || "") && d !== l) localStorage.setItem("pk_dev", d);
    else if (!d && l) PK.kvSet("dev", l);
  });
};
PK.S = { get: function(k, d) {
  try {
    var v = JSON.parse(localStorage.getItem("pk_" + k));
    return v == null ? d : v;
  } catch (e) {
    return d;
  }
}, set: function(k, v) {
  try {
    if (v == null) localStorage.removeItem("pk_" + k);
    else localStorage.setItem("pk_" + k, JSON.stringify(v));
  } catch (e) {
  }
} };
PK.tok = { access: null, until: 0 };
PK.uid = function() {
  return PK.S.get("uid", "");
};
PK.refreshing = null;
PK.raw = function(method, path, body, opt) {
  opt = opt || {};
  var headers = { "X-Device": PK.device(), "X-Request-Id": PK.uuid(), "X-Lang": PK.lang };
  if (opt.auth !== false && PK.tok.access) headers.Authorization = "Bearer " + PK.tok.access;
  if (opt.headers) Object.keys(opt.headers).forEach(function(k) {
    headers[k] = opt.headers[k];
  });
  var init = { method, headers, credentials: "omit", cache: "no-store" };
  if (body instanceof Blob || body instanceof ArrayBuffer) init.body = body;
  else if (body != null) {
    headers["Content-Type"] = "application/json";
    init.body = JSON.stringify(body);
  }
  return fetch(PK.API + path, init).then(function(r) {
    var ct = r.headers.get("Content-Type") || "";
    if (opt.blob && r.ok) return r.blob().then(function(b) {
      return { ok: true, status: r.status, data: b };
    });
    if (ct.indexOf("json") >= 0) return r.json().then(function(d) {
      return { ok: r.ok, status: r.status, data: d, error: r.ok ? null : d && d.error };
    });
    return { ok: r.ok, status: r.status, data: null, error: r.ok ? null : "http_" + r.status };
  }, function() {
    return { ok: false, status: 0, data: null, error: "network" };
  });
};
PK.refresh = function() {
  if (PK.refreshing) return PK.refreshing;
  PK.refreshing = PK.unseal(PK.S.get("rt_" + PK.uid(), null)).then(function(rt) {
    if (!rt) return false;
    return PK.raw("POST", "/v1/auth/refresh", { refresh: rt }, { auth: false }).then(function(r) {
      if (r.ok && r.data && r.data.access) {
        PK.tok.access = r.data.access;
        PK.tok.until = Date.now() + (r.data.ttl || 600) * 1e3;
        if (r.data.refresh) return PK.seal(r.data.refresh).then(function(s) {
          PK.S.set("rt_" + PK.uid(), s);
          return true;
        });
        return true;
      }
      if (r.status === 401) PK.sessionEnded();
      if (r.status === 403 && r.error === "banned") PK.sessionEnded();
      return false;
    });
  }).then(function(v) {
    PK.refreshing = null;
    return v;
  }, function() {
    PK.refreshing = null;
    return false;
  });
  return PK.refreshing;
};
PK.api = function(path, body, opt) {
  opt = opt || {};
  var go = function() {
    return PK.raw(opt.method || "POST", path, body, opt);
  };
  var pre = (!PK.tok.access || Date.now() > PK.tok.until - 3e4) && PK.uid() && opt.auth !== false ? PK.refresh() : Promise.resolve(true);
  return pre.then(go).then(function(r) {
    if (r.status === 401 && opt.auth !== false && PK.uid()) {
      PK.tok.access = null;
      return PK.refresh().then(function(ok) {
        return ok ? go() : r;
      });
    }
    return r;
  }).then(function(r) {
    if (r.status === 423 && r.error === "locked" && window.PKLock) window.PKLock.show();
    if (r.status === 503 && r.error === "maintenance" && window.PKApp) window.PKApp.maintenance(r.data && r.data.note);
    if (r.status === 403 && r.error === "banned") PK.sessionEnded();
    if (!r.ok && r.status !== 0 && r.status >= 500 && window.PKLog) window.PKLog.net(path, r.status, r.error);
    return r;
  });
};
PK.msg = function(err) {
  var m = { network: "net", rate_limited: "busy", device_limit: "deviceLimit", username_taken: "usernameTaken", bad_name: "badName", bad_title: "badName", channel_limit: "chLimit", photo_day_limit: "photoDay", storage_full: "storageFull", video_too_long: "videoLong", too_big: "videoBig", channel_banned: "banned2", ios_only: "generic" };
  return PK.t(m[err] || "generic");
};
PK.sessionEnded = function() {
  var u = PK.uid();
  if (!u) return;
  PK.S.set("rt_" + u, null);
  var list = PK.S.get("accounts", []).filter(function(a) {
    return a.uid !== u;
  });
  PK.S.set("accounts", list);
  PK.S.set("uid", list[0] ? list[0].uid : "");
  PK.tok.access = null;
  if (window.PKApp) window.PKApp.restart();
};
PK.mediaCache = {};
PK.media = function(id) {
  if (!id) return Promise.resolve(null);
  if (PK.mediaCache[id]) return PK.mediaCache[id];
  var key = "https://cache.passkal/" + id;
  var p = (window.caches ? caches.open("pk-media").then(function(c) {
    return c.match(key).then(function(hit) {
      return hit ? hit.blob() : null;
    });
  }) : Promise.resolve(null)).then(function(b) {
    if (b) return URL.createObjectURL(b);
    return PK.api("/v1/media/" + id, null, { method: "GET", blob: true }).then(function(r) {
      if (!r.ok || !r.data) {
        delete PK.mediaCache[id];
        return null;
      }
      if (window.caches) caches.open("pk-media").then(function(c) {
        c.put(key, new Response(r.data));
      });
      return URL.createObjectURL(r.data);
    });
  });
  PK.mediaCache[id] = p;
  return p;
};
PK.avatarFor = function(title, photo, cls) {
  var a = PK.avatar(title, cls);
  if (photo) PK.media(photo).then(function(u) {
    if (u) {
      a.textContent = "";
      a.style.backgroundImage = "url(" + u + ")";
    }
  });
  return a;
};
PK.theme = function() {
  var t = PK.S.get("theme", "dark");
  var real = t === "system" ? window.matchMedia("(prefers-color-scheme: light)").matches ? "light" : "dark" : t;
  document.documentElement.setAttribute("data-theme", real);
  var a = PK.S.get("accent", "");
  if (a) document.documentElement.setAttribute("data-accent", a);
  else document.documentElement.removeAttribute("data-accent");
  var meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.setAttribute("content", real === "light" ? "#FFFFFF" : "#17181B");
};
PK.applyLang = function() {
  document.documentElement.lang = PK.lang;
  document.documentElement.dir = PK.lang === "ar" ? "rtl" : "ltr";
};
