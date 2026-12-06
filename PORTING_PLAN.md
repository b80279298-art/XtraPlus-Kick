# XtraPlus-Kick (plano)

Objetivo: manter a UI/UX do **XtraPlus** (TV+Mobile, Material3/Leanback, player/cast/multistream) e trocar a camada Twitch pelas funções do **Xtra-Kick** (Kick).

## Base
- Base de código/UI: `razeNFR/XtraPlus` (namespace `com.github.andreyasadchy.xtra`, appId `com.github.razenfr.xtratv`, Compose+Views, Media3, Apollo/GraphQL Twitch, Cast, adblock Swap+/VAFT/VOD/proxy).
- Fonte das funções Kick: `tibor1234567895/Xtra-Kick` (namespace `com.xtrakick.app`, Hilt, Media3+Amazon IVS, OkHttp+serialization, Firebase, sem Cast).

## O que substituir (Twitch -> Kick)
- **Auth:** remover `repository/AuthRepository` Twitch/Helix+GQL; portar OAuth2 PKCE Kick + backend/HMAC + WebView restrito a kick.com/id.kick.com (Xtra-Kick `repository/AuthRepository` + BuildConfig KICK_*).
- **API/dados:** remover Apollo/GraphQL (`graphql/*`, `GraphQLRepository`, `HelixRepository`); portar modelos Kick (`model/kick/*`, enums, chat models) e repositórios Kick (streams/canais/categorias/clips/VODs/busca/follows) do Xtra-Kick.
- **Chat:** trocar `ui/chat` Twitch por chat websocket Kick (leitura sem login, envio/mod quando logado), emotes/badges Kick + 7TV, histórico/replay VOD, polls/predictions/points/raids/pinned conforme Kick.
- **Player:** manter UI do player XtraPlus; backend de mídia = IVS padrão + fallback Media3 (Xtra-Kick) e resolver de URLs/HLS Kick; remover lógica Twitch-only (Swap+/VAFT/VOD ad-swap, 1440p token Twitch). Manter DVR/multistream/PiP onde fizer sentido.
- **DB/entidades:** migrar Room para IDs/slug Kick (follows canais/categorias, notificações, posições, bookmarks, downloads, recent emotes/search). Reusar padrão de DAOs do Xtra-Kick.
- **Features:** seguir Xtra-Kick (follows locais+conta, import, notificações live, downloads, multiview, recompensas/streak/watch time). Sem Chromecast (Kick não tem no Xtra-Kick); decidir se mantém Cast só se houver URL reproduzível.

## O que manter do XtraPlus
- Navegação/UX TV+Mobile, temas/acentos, bottom sheets, HUD do player, multistream/PiP, configurações, estrutura de telas.

## Riscos principais
- APIs/websocket não-oficiais da Kick mudam e quebram; login depende de backend PKCE; moderação parcial; paridade chat/emotes/7TV; diferença de stack (Compose+Views vs Views/Hilt) e remoção de recursos Twitch (Cast/adblock Twitch).
