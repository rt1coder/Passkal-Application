#!/bin/bash
cd "$(dirname "$0")"
cat src/p1_entry.js src/p2_accounts.js src/p3_channels.js src/p4_bans.js src/p5_admin.js src/p6_core.js src/p7_push.js src/p8_release.js src/p9_lock.js src/p10_rooms.js src/p11_members.js src/p12_av.js src/p13_attest.js src/p14_web.js src/p15_links.js src/p16_discuss.js src/p17_admins.js src/p18_pics.js src/p19_interests.js src/p20_files.js src/p21_adreq.js src/p22_v35.js src/p23_legal.js src/p24_load.js src/p25_feedback.js dict_line.js > worker_v5.js && cp worker_v5.js worker.mjs && cp worker_v5.js worker.js && node --check worker.mjs && echo built
