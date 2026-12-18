package wagateway

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"
	"unicode"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/store/sqlstore"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	waLog "go.mau.fi/whatsmeow/util/log"
	"google.golang.org/protobuf/proto"
)

func newMediaHTTPClient() *http.Client {
	transport := &http.Transport{
		Proxy: http.ProxyFromEnvironment,
		DialContext: (&net.Dialer{
			Timeout:   10 * time.Second,
			KeepAlive: 30 * time.Second,
		}).DialContext,
		ForceAttemptHTTP2:     true,
		MaxIdleConns:          32,
		MaxIdleConnsPerHost:   16,
		MaxConnsPerHost:       16,
		IdleConnTimeout:       90 * time.Second,
		TLSHandshakeTimeout:   10 * time.Second,
		ResponseHeaderTimeout: 25 * time.Second,
		ExpectContinueTimeout: 1 * time.Second,
		ReadBufferSize:        64 * 1024,
		WriteBufferSize:       64 * 1024,
	}
	return &http.Client{
		Transport: transport,
		Timeout:   3 * time.Minute,
	}
}

func isIgnoredSystemChat(chatJID, senderJID types.JID) bool {
	if chatJID.Server == types.BroadcastServer || chatJID.Server == types.NewsletterServer {
		return true
	}
	if senderJID.Server == types.BroadcastServer || senderJID.Server == types.NewsletterServer {
		return true
	}
	return false
}

// Client wraps whatsmeow.Client with a simplified, gomobile-safe API.
type Client struct {
	cli       *whatsmeow.Client
	container *sqlstore.Container
	db        *sql.DB
	listener  WaEventListener
	qrCancel  context.CancelFunc
	mu        sync.Mutex

	// kept so the client can be rebuilt on a clean device after a session reset
	dbPath string
	logger waLog.Logger

	// thread-safe caches for resolved contact/group display names, phones, and WhatsApp bio/about
	cacheMu    sync.RWMutex
	nameCache  map[string]string
	phoneCache map[string]string
	bioCache   map[string]string
	bioFetched map[string]bool
}

// NewClient initializes a new WhatsApp Gateway client with local SQLite session storage.
func NewClient(dbPath string, listener WaEventListener) (*Client, error) {
	logger := waLog.Stdout("WAGateway", "INFO", true)
	db, container, device, err := initStore(dbPath, logger)
	if err != nil {
		return nil, err
	}

	cli := whatsmeow.NewClient(device, logger)
	cli.SetMediaHTTPClient(newMediaHTTPClient())
	client := &Client{
		cli:        cli,
		container:  container,
		db:         db,
		listener:   listener,
		dbPath:     dbPath,
		logger:     logger,
		nameCache:  make(map[string]string),
		phoneCache: make(map[string]string),
		bioCache:   make(map[string]string),
		bioFetched: make(map[string]bool),
	}

	cli.AddEventHandler(func(rawEvt interface{}) {
		client.handleEvent(rawEvt)
	})

	return client, nil
}

func (c *Client) handleEvent(rawEvt interface{}) {
	if c.listener == nil {
		return
	}

	switch evt := rawEvt.(type) {
	case *events.Connected:
		c.listener.OnConnectionStatus("Connected")
	case *events.Disconnected:
		c.listener.OnConnectionStatus("Disconnected")
	case *events.LoggedOut:
		c.listener.OnConnectionStatus("Logged out")
	case *events.CallOffer:
		ctx := context.Background()
		rawCaller := evt.From.ToNonAD()
		callerJID := c.resolvePhoneJID(ctx, rawCaller, evt.CallCreator.ToNonAD())
		if isIgnoredSystemChat(callerJID, rawCaller) {
			return
		}
		callerStr := callerJID.String()
		if callerJID.Server == types.DefaultUserServer && callerJID.User != "" {
			c.setCachedPhone(callerStr, callerJID.User)
		}
		if name := c.lookupContactName(ctx, "", callerJID, rawCaller); name != "" {
			c.setCachedName(callerStr, name)
		}
		isVideo := false
		if evt.Data != nil {
			if _, ok := evt.Data.GetOptionalChildByTag("video"); ok {
				isVideo = true
			}
		}
		c.listener.OnCallEvent(callerStr, callerStr, isVideo, false, "incoming", evt.CallID, evt.Timestamp.Unix())

	case *events.CallOfferNotice:
		ctx := context.Background()
		rawCaller := evt.From.ToNonAD()
		callerJID := c.resolvePhoneJID(ctx, rawCaller, evt.CallCreator.ToNonAD())
		rawGroup := evt.GroupJID.ToNonAD()
		isGroup := !rawGroup.IsEmpty() || strings.EqualFold(evt.Type, "group")
		chatJID := rawGroup
		if chatJID.IsEmpty() {
			chatJID = callerJID
		}
		if isIgnoredSystemChat(chatJID, callerJID) {
			return
		}
		callerStr := callerJID.String()
		chatStr := chatJID.String()
		if name := c.lookupContactName(ctx, "", callerJID, rawCaller); name != "" {
			c.setCachedName(callerStr, name)
		}
		if isGroup {
			_ = c.lookupGroupName(ctx, chatJID)
		}
		isVideo := strings.EqualFold(evt.Media, "video")
		if !isVideo && evt.Data != nil {
			if _, ok := evt.Data.GetOptionalChildByTag("video"); ok {
				isVideo = true
			}
		}
		c.listener.OnCallEvent(callerStr, chatStr, isVideo, isGroup, "incoming", evt.CallID, evt.Timestamp.Unix())

	case *events.CallTerminate:
		ctx := context.Background()
		rawCaller := evt.From.ToNonAD()
		callerJID := c.resolvePhoneJID(ctx, rawCaller, evt.CallCreator.ToNonAD())
		if isIgnoredSystemChat(callerJID, rawCaller) {
			return
		}
		callerStr := callerJID.String()
		reasonLower := strings.ToLower(strings.TrimSpace(evt.Reason))
		status := "ended"
		if reasonLower == "" || strings.Contains(reasonLower, "timeout") || strings.Contains(reasonLower, "missed") {
			status = "missed"
		}
		c.listener.OnCallEvent(callerStr, callerStr, false, false, status, evt.CallID, evt.Timestamp.Unix())

	case *events.Message:
		if isIgnoredSystemChat(evt.Info.Chat.ToNonAD(), evt.Info.Sender.ToNonAD()) {
			return
		}

		// Resolve @lid -> @s.whatsapp.net when available and cache contact/group display names
		// purely via local store lookups & read-only group metadata (never sends read receipts).
		sender, chat := c.resolveAndCacheMessageMeta(evt)
		msgID := string(evt.Info.ID)
		ts := evt.Info.Timestamp.Unix()

		if evt.Message != nil {
			// 1. Handle ProtocolMessage (Anti-Delete REVOKE & MESSAGE_EDIT) before IsFromMe check
			// so both contact revokes/edits and multi-device edits stay accurate locally.
			protoMsg := evt.Message.GetProtocolMessage()
			if protoMsg == nil && evt.Message.GetEditedMessage() != nil && evt.Message.GetEditedMessage().GetMessage() != nil {
				protoMsg = evt.Message.GetEditedMessage().GetMessage().GetProtocolMessage()
			}
			if protoMsg != nil && protoMsg.Type != nil {
				switch *protoMsg.Type {
				case waE2E.ProtocolMessage_REVOKE:
					targetID := ""
					if protoMsg.GetKey() != nil {
						targetID = protoMsg.GetKey().GetID()
					}
					if targetID != "" {
						c.listener.OnMessageRevoked(chat, sender, targetID, evt.Info.IsFromMe, ts)
					}
					return
				case waE2E.ProtocolMessage_MESSAGE_EDIT:
					targetID := ""
					if protoMsg.GetKey() != nil {
						targetID = protoMsg.GetKey().GetID()
					}
					newText := extractPlainTextOrCaption(protoMsg.GetEditedMessage())
					if targetID != "" && newText != "" {
						c.listener.OnMessageEdited(chat, sender, targetID, newText, evt.Info.IsFromMe, ts)
					}
					return
				}
			}

			// 2. Handle emoji ReactionMessage
			if reactMsg := evt.Message.GetReactionMessage(); reactMsg != nil {
				targetID := ""
				if reactMsg.GetKey() != nil {
					targetID = reactMsg.GetKey().GetID()
				}
				if targetID != "" {
					c.listener.OnReaction(chat, sender, targetID, reactMsg.GetText(), evt.Info.IsFromMe, ts)
				}
				return
			}
		}

		// Never forward our own regular outgoing messages back into the agent, otherwise the
		// agent would reply to itself.
		if evt.Info.IsFromMe {
			return
		}

		innerMsg, isViewOnce := unwrapViewOnceMessage(evt.Message)
		if innerMsg == nil {
			return
		}
		replyToID, replyToSender, replyToPreview := c.extractQuoteInfo(context.Background(), innerMsg)

		// Media support: wrap inside waE2E.Message before marshalling so DownloadMedia
		// (which unmarshals waE2E.Message) can always decrypt and fetch the media bytes.
		if img := innerMsg.GetImageMessage(); img != nil {
			vo := isViewOnce || img.GetViewOnce()
			wrapper := &waE2E.Message{ImageMessage: img}
			if payload, err := proto.Marshal(wrapper); err == nil {
				c.listener.OnMedia(sender, chat, evt.Info.IsGroup, "image",
					img.GetMimetype(),
					img.GetCaption(),
					"",
					msgID, ts, vo, replyToID, replyToSender, replyToPreview, payload)
			}
			return
		}
		if aud := innerMsg.GetAudioMessage(); aud != nil {
			vo := isViewOnce || aud.GetViewOnce()
			wrapper := &waE2E.Message{AudioMessage: aud}
			if payload, err := proto.Marshal(wrapper); err == nil {
				c.listener.OnMedia(sender, chat, evt.Info.IsGroup, "audio",
					aud.GetMimetype(),
					"",
					"",
					msgID, ts, vo, replyToID, replyToSender, replyToPreview, payload)
			}
			return
		}
		if vid := innerMsg.GetVideoMessage(); vid != nil {
			vo := isViewOnce || vid.GetViewOnce()
			wrapper := &waE2E.Message{VideoMessage: vid}
			if payload, err := proto.Marshal(wrapper); err == nil {
				c.listener.OnMedia(sender, chat, evt.Info.IsGroup, "video",
					vid.GetMimetype(),
					vid.GetCaption(),
					"",
					msgID, ts, vo, replyToID, replyToSender, replyToPreview, payload)
			}
			return
		}
		if doc := innerMsg.GetDocumentMessage(); doc != nil {
			wrapper := &waE2E.Message{DocumentMessage: doc}
			if payload, err := proto.Marshal(wrapper); err == nil {
				c.listener.OnMedia(sender, chat, evt.Info.IsGroup, "document",
					doc.GetMimetype(),
					doc.GetCaption(),
					doc.GetFileName(),
					msgID, ts, isViewOnce, replyToID, replyToSender, replyToPreview, payload)
			}
			return
		}
		if stk := innerMsg.GetStickerMessage(); stk != nil {
			wrapper := &waE2E.Message{StickerMessage: stk}
			if payload, err := proto.Marshal(wrapper); err == nil {
				mime := stk.GetMimetype()
				if strings.TrimSpace(mime) == "" {
					mime = "image/webp"
				}
				c.listener.OnMedia(sender, chat, evt.Info.IsGroup, "sticker",
					mime,
					"",
					"stiker.webp",
					msgID, ts, isViewOnce, replyToID, replyToSender, replyToPreview, payload)
			}
			return
		}

		text := extractPlainTextOrCaption(innerMsg)
		if text == "" {
			return
		}

		c.listener.OnMessage(sender, chat, evt.Info.IsGroup, text, msgID, ts, replyToID, replyToSender, replyToPreview)
	}
}

func unwrapViewOnceMessage(msg *waE2E.Message) (*waE2E.Message, bool) {
	current := msg
	isViewOnce := false
	for i := 0; i < 4 && current != nil; i++ {
		if vo := current.GetViewOnceMessage(); vo != nil && vo.GetMessage() != nil {
			isViewOnce = true
			current = vo.GetMessage()
			continue
		}
		if vo2 := current.GetViewOnceMessageV2(); vo2 != nil && vo2.GetMessage() != nil {
			isViewOnce = true
			current = vo2.GetMessage()
			continue
		}
		if voExt := current.GetViewOnceMessageV2Extension(); voExt != nil && voExt.GetMessage() != nil {
			isViewOnce = true
			current = voExt.GetMessage()
			continue
		}
		break
	}
	return current, isViewOnce
}

func extractPlainTextOrCaption(msg *waE2E.Message) string {
	inner, isVO := unwrapViewOnceMessage(msg)
	if inner == nil {
		return ""
	}
	var res string
	switch {
	case inner.GetConversation() != "":
		res = inner.GetConversation()
	case inner.GetExtendedTextMessage() != nil && inner.GetExtendedTextMessage().GetText() != "":
		res = inner.GetExtendedTextMessage().GetText()
	case inner.GetImageMessage() != nil:
		if capStr := inner.GetImageMessage().GetCaption(); capStr != "" {
			res = "[Foto] " + capStr
		} else {
			res = "[Foto]"
		}
	case inner.GetVideoMessage() != nil:
		if capStr := inner.GetVideoMessage().GetCaption(); capStr != "" {
			res = "[Video] " + capStr
		} else {
			res = "[Video]"
		}
	case inner.GetAudioMessage() != nil:
		res = "[Voice Note / Audio]"
	case inner.GetDocumentMessage() != nil:
		if fn := inner.GetDocumentMessage().GetFileName(); fn != "" {
			res = "[Dokumen] " + fn
		} else {
			res = "[Dokumen]"
		}
	case inner.GetStickerMessage() != nil:
		res = "[Stiker]"
	}
	if isVO && res != "" && !strings.HasPrefix(res, "[Sekali Lihat]") {
		return "[Sekali Lihat] " + res
	}
	return res
}

func extractContextInfo(msg *waE2E.Message) *waE2E.ContextInfo {
	if msg == nil {
		return nil
	}
	switch {
	case msg.GetExtendedTextMessage() != nil:
		return msg.GetExtendedTextMessage().GetContextInfo()
	case msg.GetImageMessage() != nil:
		return msg.GetImageMessage().GetContextInfo()
	case msg.GetVideoMessage() != nil:
		return msg.GetVideoMessage().GetContextInfo()
	case msg.GetAudioMessage() != nil:
		return msg.GetAudioMessage().GetContextInfo()
	case msg.GetDocumentMessage() != nil:
		return msg.GetDocumentMessage().GetContextInfo()
	case msg.GetStickerMessage() != nil:
		return msg.GetStickerMessage().GetContextInfo()
	default:
		return nil
	}
}

func (c *Client) extractQuoteInfo(ctx context.Context, msg *waE2E.Message) (string, string, string) {
	ctxInfo := extractContextInfo(msg)
	if ctxInfo == nil {
		return "", "", ""
	}
	stanzaID := strings.TrimSpace(ctxInfo.GetStanzaID())
	if stanzaID == "" && ctxInfo.GetQuotedMessage() == nil {
		return "", "", ""
	}
	senderStr := strings.TrimSpace(ctxInfo.GetParticipant())
	if parsed := parseJIDOrEmpty(senderStr); !parsed.IsEmpty() {
		resolved := c.resolvePhoneJID(ctx, parsed)
		if name := c.lookupContactName(ctx, "", resolved, parsed); name != "" {
			senderStr = name
		} else if resolved.Server == types.DefaultUserServer && resolved.User != "" {
			senderStr = "+" + resolved.User
		}
	}
	preview := strings.TrimSpace(extractPlainTextOrCaption(ctxInfo.GetQuotedMessage()))
	return stanzaID, senderStr, preview
}

func (c *Client) setCachedName(jidStr, name string) {
	name = strings.TrimSpace(name)
	if jidStr == "" || name == "" {
		return
	}
	c.cacheMu.Lock()
	if c.nameCache == nil {
		c.nameCache = make(map[string]string)
	}
	c.nameCache[jidStr] = name
	c.cacheMu.Unlock()
}

func (c *Client) setCachedPhone(jidStr, phone string) {
	phone = strings.TrimSpace(phone)
	if jidStr == "" || phone == "" {
		return
	}
	c.cacheMu.Lock()
	if c.phoneCache == nil {
		c.phoneCache = make(map[string]string)
	}
	c.phoneCache[jidStr] = phone
	c.cacheMu.Unlock()
}

func (c *Client) setCachedBio(jidStr, bio string) {
	if jidStr == "" {
		return
	}
	bio = strings.TrimSpace(bio)
	c.cacheMu.Lock()
	if c.bioCache == nil {
		c.bioCache = make(map[string]string)
	}
	if c.bioFetched == nil {
		c.bioFetched = make(map[string]bool)
	}
	c.bioFetched[jidStr] = true
	if bio != "" {
		c.bioCache[jidStr] = bio
	}
	c.cacheMu.Unlock()
}

// resolvePhoneJID prefers a phone-number JID (@s.whatsapp.net) over an @lid JID,
// checking SenderAlt/RecipientAlt first and falling back to whatsmeow's local LID store.
func (c *Client) resolvePhoneJID(ctx context.Context, primary types.JID, alts ...types.JID) types.JID {
	cleanPrimary := primary.ToNonAD()
	if cleanPrimary.Server == types.DefaultUserServer && cleanPrimary.User != "" {
		return cleanPrimary
	}
	for _, alt := range alts {
		cleanAlt := alt.ToNonAD()
		if !cleanAlt.IsEmpty() && cleanAlt.Server == types.DefaultUserServer && cleanAlt.User != "" {
			return cleanAlt
		}
	}
	if cleanPrimary.Server == types.HiddenUserServer && c.cli != nil && c.cli.Store != nil && c.cli.Store.LIDs != nil {
		if pn, err := c.cli.Store.LIDs.GetPNForLID(ctx, cleanPrimary); err == nil && !pn.IsEmpty() {
			cleanPN := pn.ToNonAD()
			if cleanPN.Server == types.DefaultUserServer && cleanPN.User != "" {
				return cleanPN
			}
		}
	}
	return cleanPrimary
}

// lookupContactName reads WhatsApp's local synced contact store (saved name / business name / pushName)
// and falls back to the live incoming WhatsApp profile name (PushName) with zero read-receipt leaks.
func (c *Client) lookupContactName(ctx context.Context, pushName string, jids ...types.JID) string {
	var storedPushName string
	if c.cli != nil && c.cli.Store != nil && c.cli.Store.Contacts != nil {
		for _, jid := range jids {
			clean := jid.ToNonAD()
			if clean.IsEmpty() {
				continue
			}
			info, err := c.cli.Store.Contacts.GetContact(ctx, clean)
			if err != nil || !info.Found {
				continue
			}
			if name := strings.TrimSpace(info.FullName); name != "" {
				return name
			}
			if name := strings.TrimSpace(info.FirstName); name != "" {
				return name
			}
			if name := strings.TrimSpace(info.BusinessName); name != "" {
				return name
			}
			if storedPushName == "" {
				storedPushName = strings.TrimSpace(info.PushName)
			}
		}
	}
	if livePush := strings.TrimSpace(pushName); livePush != "" {
		return livePush
	}
	return storedPushName
}

// lookupUserBio fetches a WhatsApp user's About/Bio ("Status") and optional verified business name
// via a read-only GetUserInfo IQ query (never sends read receipts or presence). Results are cached.
func (c *Client) lookupUserBio(ctx context.Context, jids ...types.JID) string {
	var target types.JID
	for _, jid := range jids {
		clean := jid.ToNonAD()
		if clean.IsEmpty() || clean.Server == types.GroupServer {
			continue
		}
		if clean.Server == types.DefaultUserServer {
			target = clean
			break
		}
		if target.IsEmpty() {
			target = clean
		}
	}
	if target.IsEmpty() {
		return ""
	}
	key := target.String()

	c.cacheMu.RLock()
	alreadyFetched := c.bioFetched[key]
	cachedBio := c.bioCache[key]
	c.cacheMu.RUnlock()
	if alreadyFetched {
		return cachedBio
	}

	if c.cli == nil || !c.cli.IsConnected() {
		return ""
	}
	qCtx, cancel := context.WithTimeout(ctx, 3*time.Second)
	defer cancel()

	userMap, err := c.cli.GetUserInfo(qCtx, []types.JID{target})
	if err != nil {
		return ""
	}
	var bio string
	var verifiedName string
	if info, ok := userMap[target]; ok {
		bio = strings.TrimSpace(info.Status)
		if info.VerifiedName != nil && info.VerifiedName.Details != nil {
			verifiedName = strings.TrimSpace(info.VerifiedName.Details.GetVerifiedName())
		}
	} else {
		for _, info := range userMap {
			bio = strings.TrimSpace(info.Status)
			if info.VerifiedName != nil && info.VerifiedName.Details != nil {
				verifiedName = strings.TrimSpace(info.VerifiedName.Details.GetVerifiedName())
			}
			break
		}
	}

	c.setCachedBio(key, bio)
	for _, jid := range jids {
		clean := jid.ToNonAD()
		if !clean.IsEmpty() {
			c.setCachedBio(clean.String(), bio)
		}
	}
	if verifiedName != "" {
		c.cacheMu.RLock()
		existingName := c.nameCache[key]
		c.cacheMu.RUnlock()
		if existingName == "" {
			c.setCachedName(key, verifiedName)
			for _, jid := range jids {
				clean := jid.ToNonAD()
				if !clean.IsEmpty() {
					c.setCachedName(clean.String(), verifiedName)
				}
			}
		}
	}
	return bio
}

// lookupGroupName returns the cached WhatsApp group subject (and caches group description/topic)
// via a read-only IQ query.
func (c *Client) lookupGroupName(ctx context.Context, groupJID types.JID) string {
	clean := groupJID.ToNonAD()
	if clean.IsEmpty() || clean.Server != types.GroupServer {
		return ""
	}
	key := clean.String()

	c.cacheMu.RLock()
	cached := c.nameCache[key]
	c.cacheMu.RUnlock()
	if cached != "" {
		return cached
	}

	if c.cli == nil || !c.cli.IsConnected() {
		return ""
	}
	qCtx, cancel := context.WithTimeout(ctx, 3*time.Second)
	defer cancel()
	info, err := c.cli.GetGroupInfo(qCtx, clean)
	if err != nil || info == nil {
		return ""
	}
	name := strings.TrimSpace(info.GroupName.Name)
	if name != "" {
		c.setCachedName(key, name)
	}
	c.setCachedBio(key, info.GroupTopic.Topic)
	return name
}

func (c *Client) resolveAndCacheMessageMeta(evt *events.Message) (string, string) {
	ctx := context.Background()
	rawSender := evt.Info.Sender.ToNonAD()
	rawChat := evt.Info.Chat.ToNonAD()

	resolvedSender := c.resolvePhoneJID(ctx, rawSender, evt.Info.SenderAlt)
	senderStr := resolvedSender.String()

	if resolvedSender.Server == types.DefaultUserServer && resolvedSender.User != "" {
		c.setCachedPhone(senderStr, resolvedSender.User)
		c.setCachedPhone(rawSender.String(), resolvedSender.User)
	}

	senderName := c.lookupContactName(ctx, evt.Info.PushName, resolvedSender, rawSender)
	if senderName != "" {
		c.setCachedName(senderStr, senderName)
		c.setCachedName(rawSender.String(), senderName)
	}

	if evt.Info.IsGroup || rawChat.Server == types.GroupServer {
		chatStr := rawChat.String()
		_ = c.lookupGroupName(ctx, rawChat)
		return senderStr, chatStr
	}

	resolvedChat := c.resolvePhoneJID(ctx, rawChat, evt.Info.SenderAlt, evt.Info.RecipientAlt, resolvedSender)
	chatStr := resolvedChat.String()
	if resolvedChat.Server == types.DefaultUserServer && resolvedChat.User != "" {
		c.setCachedPhone(chatStr, resolvedChat.User)
		c.setCachedPhone(rawChat.String(), resolvedChat.User)
	}
	chatName := c.lookupContactName(ctx, evt.Info.PushName, resolvedChat, rawChat, resolvedSender)
	if chatName != "" {
		c.setCachedName(chatStr, chatName)
		c.setCachedName(rawChat.String(), chatName)
	}
	// Fetch & cache WhatsApp user Bio/About (and verified business name fallback) once per contact
	_ = c.lookupUserBio(ctx, resolvedChat, rawChat, resolvedSender)
	return senderStr, chatStr
}

// GetDisplayName resolves a human-readable contact name (saved WhatsApp name or PushName)
// or group subject for the given JID without sending any read receipt or presence.
func (c *Client) GetDisplayName(jidStr string) string {
	trimmed := strings.TrimSpace(jidStr)
	if trimmed == "" {
		return ""
	}
	jid := parseJIDOrEmpty(trimmed)
	key := trimmed
	if !jid.IsEmpty() {
		jid = jid.ToNonAD()
		key = jid.String()
	}

	c.cacheMu.RLock()
	cached := c.nameCache[key]
	if cached == "" && key != trimmed {
		cached = c.nameCache[trimmed]
	}
	c.cacheMu.RUnlock()
	if cached != "" {
		return cached
	}

	if jid.IsEmpty() || jid.Server == types.BroadcastServer || jid.Server == types.NewsletterServer {
		return ""
	}
	ctx := context.Background()
	if jid.Server == types.GroupServer {
		return c.lookupGroupName(ctx, jid)
	}

	resolved := c.resolvePhoneJID(ctx, jid)
	name := c.lookupContactName(ctx, "", resolved, jid)
	if name != "" {
		c.setCachedName(key, name)
		c.setCachedName(resolved.String(), name)
		return name
	}
	// Try read-only GetUserInfo as a fallback for Verified Business Name
	_ = c.lookupUserBio(ctx, resolved, jid)
	c.cacheMu.RLock()
	fallbackName := c.nameCache[resolved.String()]
	if fallbackName == "" {
		fallbackName = c.nameCache[key]
	}
	c.cacheMu.RUnlock()
	return fallbackName
}

// GetBio returns the WhatsApp profile About/Bio ("Status") for a user JID, or the group
// description ("Topic") for a group JID, via read-only queries without sending read receipts.
func (c *Client) GetBio(jidStr string) string {
	trimmed := strings.TrimSpace(jidStr)
	if trimmed == "" {
		return ""
	}
	jid := parseJIDOrEmpty(trimmed)
	key := trimmed
	if !jid.IsEmpty() {
		jid = jid.ToNonAD()
		key = jid.String()
	}

	c.cacheMu.RLock()
	fetched := c.bioFetched[key]
	cached := c.bioCache[key]
	c.cacheMu.RUnlock()
	if fetched {
		return cached
	}

	if jid.IsEmpty() || jid.Server == types.BroadcastServer || jid.Server == types.NewsletterServer {
		return ""
	}
	ctx := context.Background()
	if jid.Server == types.GroupServer {
		_ = c.lookupGroupName(ctx, jid)
		c.cacheMu.RLock()
		groupBio := c.bioCache[key]
		c.cacheMu.RUnlock()
		return groupBio
	}

	resolved := c.resolvePhoneJID(ctx, jid)
	return c.lookupUserBio(ctx, resolved, jid)
}

// ResolvePhone returns the international phone digits (e.g. "628123456789") for a user JID
// or LID using WhatsApp's local LID->PN store. Returns "" for groups or unmapped LIDs.
func (c *Client) ResolvePhone(jidStr string) string {
	trimmed := strings.TrimSpace(jidStr)
	if trimmed == "" {
		return ""
	}
	jid := parseJIDOrEmpty(trimmed)
	if jid.IsEmpty() {
		return ""
	}
	clean := jid.ToNonAD()
	if clean.Server == types.GroupServer || clean.Server == types.BroadcastServer || clean.Server == types.NewsletterServer {
		return ""
	}
	if clean.Server == types.DefaultUserServer && clean.User != "" {
		return clean.User
	}

	key := clean.String()
	c.cacheMu.RLock()
	cached := c.phoneCache[key]
	c.cacheMu.RUnlock()
	if cached != "" {
		return cached
	}

	resolved := c.resolvePhoneJID(context.Background(), clean)
	if resolved.Server == types.DefaultUserServer && resolved.User != "" {
		c.setCachedPhone(key, resolved.User)
		c.setCachedPhone(resolved.String(), resolved.User)
		return resolved.User
	}
	return ""
}

// Connect establishes the connection to WhatsApp. If a linked session exists in the
// local store it is resumed, otherwise the QR pairing channel is started.
//
// It uses Store.ID (not IsLoggedIn) to decide which path to take: in this version of
// whatsmeow IsLoggedIn() is a runtime flag that only becomes true once the socket has
// authenticated, so right after a process restart it is still false even though a
// session is stored. Requesting GetQRChannel with a stored user ID fails with
// ErrQRStoreContainsID ("GetQRChannel can only be called when there's no user ID in
// the client's Store"), which is what broke session persistence before.
func (c *Client) Connect() error {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.connectLocked()
}

func (c *Client) connectLocked() error {
	if c.cli == nil {
		return errors.New("client not initialized")
	}

	if c.cli.IsConnected() {
		if c.listener != nil {
			c.listener.OnConnectionStatus("Connected")
		}
		return nil
	}

	// A stored user ID means this device is already linked to a WhatsApp account:
	// resume it instead of asking for a new QR code.
	if c.cli.Store.ID != nil {
		if c.listener != nil {
			c.listener.OnConnectionStatus("Menyambungkan ulang sesi tersimpan...")
		}
		err := c.cli.Connect()
		if err != nil {
			if c.listener != nil {
				c.listener.OnConnectionStatus(fmt.Sprintf("Error: %v", err))
			}
			return err
		}
		return nil
	}

	// No stored session: listen for QR code
	if c.listener != nil {
		c.listener.OnConnectionStatus("Waiting for QR")
	}

	ctx, cancel := context.WithCancel(context.Background())
	c.qrCancel = cancel

	qrChan, err := c.cli.GetQRChannel(ctx)
	if err != nil {
		cancel()
		if c.listener != nil {
			c.listener.OnConnectionStatus(fmt.Sprintf("Error: %v", err))
		}
		return fmt.Errorf("failed to get QR channel: %w", err)
	}

	err = c.cli.Connect()
	if err != nil {
		cancel()
		if c.listener != nil {
			c.listener.OnConnectionStatus(fmt.Sprintf("Error: %v", err))
		}
		return fmt.Errorf("failed to connect: %w", err)
	}

	go func() {
		for item := range qrChan {
			switch item.Event {
			case "code":
				if c.listener != nil {
					c.listener.OnQRCode(item.Code)
					c.listener.OnConnectionStatus("Waiting for QR")
				}
			case "success":
				if c.listener != nil {
					c.listener.OnConnectionStatus("Connected")
				}
			case "timeout":
				if c.listener != nil {
					c.listener.OnConnectionStatus("QR Timeout")
				}
			case "error":
				if c.listener != nil {
					errStr := "QR pairing error"
					if item.Error != nil {
						errStr = item.Error.Error()
					}
					c.listener.OnConnectionStatus(fmt.Sprintf("Error: %s", errStr))
				}
			}
		}
	}()

	return nil
}

// PairPhone requests an 8-digit pairing code from WhatsApp to link via phone number instead of scanning QR.
func (c *Client) PairPhone(phone string) (string, error) {
	c.mu.Lock()
	defer c.mu.Unlock()

	if c.cli == nil {
		return "", errors.New("client not initialized")
	}

	// Store.ID is the reliable "device is linked" check (see Connect). Re-pairing an
	// already linked device is rejected by WhatsApp itself, so fail early with a
	// message the UI can act on instead of surfacing ErrQRStoreContainsID.
	if c.cli.Store.ID != nil {
		return "", errors.New("sesi sudah tertaut; pakai Hubungkan, atau putuskan sesi dulu untuk menautkan ulang")
	}

	// Clean phone number (strip '+', spaces, dashes)
	var sb strings.Builder
	for _, r := range phone {
		if unicode.IsDigit(r) {
			sb.WriteRune(r)
		}
	}
	cleaned := sb.String()
	if len(cleaned) <= 6 {
		return "", errors.New("phone number is too short")
	}
	if strings.HasPrefix(cleaned, "0") {
		return "", errors.New("phone number must include international country code (e.g. 628...)")
	}

	// Ensure connected to WhatsApp websocket
	if !c.cli.IsConnected() {
		if c.listener != nil {
			c.listener.OnConnectionStatus("Connecting for pairing code...")
		}
		if c.qrCancel != nil {
			c.qrCancel()
		}
		ctx, cancel := context.WithCancel(context.Background())
		c.qrCancel = cancel

		qrChan, err := c.cli.GetQRChannel(ctx)
		if err != nil {
			cancel()
			return "", fmt.Errorf("failed to get pairing channel: %w", err)
		}

		err = c.cli.Connect()
		if err != nil {
			cancel()
			return "", fmt.Errorf("failed to connect: %w", err)
		}

		// Wait for first QR event to ensure websocket connection is ready
		select {
		case item, ok := <-qrChan:
			if !ok {
				return "", errors.New("pairing channel closed unexpectedly")
			}
			if item.Event == "error" {
				return "", fmt.Errorf("connection error: %v", item.Error)
			}
		case <-time.After(15 * time.Second):
			return "", errors.New("timeout waiting for connection to establish")
		}

		// Continue listening to channel so success/timeout events are reported
		go func() {
			for item := range qrChan {
				switch item.Event {
				case "success":
					if c.listener != nil {
						c.listener.OnConnectionStatus("Connected")
					}
				case "timeout":
					if c.listener != nil {
						c.listener.OnConnectionStatus("Pairing Timeout")
					}
				case "error":
					if c.listener != nil {
						errStr := "Pairing error"
						if item.Error != nil {
							errStr = item.Error.Error()
						}
						c.listener.OnConnectionStatus(fmt.Sprintf("Error: %s", errStr))
					}
				}
			}
		}()
	}

	ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
	defer cancel()

	code, err := c.cli.PairPhone(ctx, cleaned, true, whatsmeow.PairClientChrome, "Chrome (Linux)")
	if err != nil {
		if c.listener != nil {
			c.listener.OnConnectionStatus(fmt.Sprintf("Pair error: %v", err))
		}
		return "", fmt.Errorf("failed to request pairing code: %w", err)
	}

	if c.listener != nil {
		c.listener.OnPairingCode(code)
		c.listener.OnConnectionStatus("Waiting for code entry")
	}

	return code, nil
}

// Disconnect closes the active connection.
func (c *Client) Disconnect() {
	c.mu.Lock()
	defer c.mu.Unlock()

	if c.qrCancel != nil {
		c.qrCancel()
		c.qrCancel = nil
	}

	if c.cli != nil && c.cli.IsConnected() {
		c.cli.Disconnect()
	}

	if c.listener != nil {
		c.listener.OnConnectionStatus("Disconnected")
	}
}

// IsLoggedIn reports whether this client is currently authenticated with WhatsApp.
//
// Note that whatsmeow keeps this as a runtime flag: it is false right after the
// process starts, before Connect() has completed. Use HasSession() to ask whether a
// linked session is stored on disk.
func (c *Client) IsLoggedIn() bool {
	if c.cli == nil {
		return false
	}
	return c.cli.IsLoggedIn()
}

// HasSession reports whether a linked WhatsApp session is stored locally, i.e. the
// device does not need to be paired again. This stays true across app restarts, so it
// is what the UI should use to show "sesi tersimpan" and to enable auto-reconnect.
func (c *Client) HasSession() bool {
	if c.cli == nil {
		return false
	}
	return c.cli.Store.ID != nil
}

// IsConnected checks whether the client is currently connected.
func (c *Client) IsConnected() bool {
	if c.cli == nil {
		return false
	}
	return c.cli.IsConnected()
}

// resolveRecipient accepts either a full JID ("62812...@s.whatsapp.net") or a bare
// phone number and returns the JID to send to.
func resolveRecipient(target string) (types.JID, error) {
	if strings.TrimSpace(target) == "" {
		return types.EmptyJID, errors.New("target recipient cannot be empty")
	}

	if strings.Contains(target, "@") {
		jid, err := types.ParseJID(target)
		if err != nil {
			return types.EmptyJID, fmt.Errorf("invalid JID: %w", err)
		}
		return jid, nil
	}

	// Clean phone number (strip '+', spaces, dashes)
	var sb strings.Builder
	for _, r := range target {
		if unicode.IsDigit(r) {
			sb.WriteRune(r)
		}
	}
	cleaned := sb.String()
	if cleaned == "" {
		return types.EmptyJID, errors.New("invalid phone number")
	}
	return types.NewJID(cleaned, types.DefaultUserServer), nil
}

// parseJIDOrEmpty parses an optional JID, returning types.EmptyJID when it is blank or
// malformed. MarkRead accepts an empty sender for direct chats.
func parseJIDOrEmpty(raw string) types.JID {
	if strings.TrimSpace(raw) == "" {
		return types.EmptyJID
	}
	jid, err := types.ParseJID(raw)
	if err != nil {
		return types.EmptyJID
	}
	return jid
}

// SendText sends a plain text message and returns the WhatsApp message ID
// (SendResponse.ID). The ID is what MarkRead and EditText operate on.
func (c *Client) SendText(target string, text string) (string, error) {
	cli := c.cli
	if cli == nil || !cli.IsConnected() {
		return "", errors.New("client is not connected")
	}

	if strings.TrimSpace(text) == "" {
		return "", errors.New("message text cannot be empty")
	}

	recipient, err := resolveRecipient(target)
	if err != nil {
		return "", err
	}

	msg := &waE2E.Message{
		Conversation: proto.String(text),
	}

	resp, err := cli.SendMessage(context.Background(), recipient, msg)
	if err != nil {
		return "", fmt.Errorf("failed to send message: %w", err)
	}

	return string(resp.ID), nil
}

// SendTextReply sends a text message quoting a specific previous message (ContextInfo).
func (c *Client) SendTextReply(target, text, quotedMsgID, quotedParticipant, quotedText string) (string, error) {
	if strings.TrimSpace(quotedMsgID) == "" {
		return c.SendText(target, text)
	}
	cli := c.cli
	if cli == nil || !cli.IsConnected() {
		return "", errors.New("client is not connected")
	}
	if strings.TrimSpace(text) == "" {
		return "", errors.New("message text cannot be empty")
	}
	recipient, err := resolveRecipient(target)
	if err != nil {
		return "", err
	}

	partStr := strings.TrimSpace(quotedParticipant)
	if partStr == "" {
		partStr = recipient.String()
	} else if parsed := parseJIDOrEmpty(partStr); !parsed.IsEmpty() {
		partStr = parsed.ToNonAD().String()
	} else {
		partStr = recipient.String()
	}

	msg := &waE2E.Message{
		ExtendedTextMessage: &waE2E.ExtendedTextMessage{
			Text: proto.String(text),
			ContextInfo: &waE2E.ContextInfo{
				StanzaID:      proto.String(quotedMsgID),
				Participant:   proto.String(partStr),
				QuotedMessage: &waE2E.Message{Conversation: proto.String(quotedText)},
			},
		},
	}

	resp, err := cli.SendMessage(context.Background(), recipient, msg)
	if err != nil {
		return "", fmt.Errorf("failed to send quoted reply: %w", err)
	}
	return string(resp.ID), nil
}

// SendReaction sends (or removes when emoji == "") a WhatsApp emoji reaction on targetMsgID.
func (c *Client) SendReaction(chat string, sender string, targetMsgID string, emoji string) error {
	cli := c.cli
	if cli == nil || !cli.IsConnected() {
		return errors.New("client is not connected")
	}
	if strings.TrimSpace(targetMsgID) == "" {
		return errors.New("target message ID cannot be empty")
	}
	chatJID, err := resolveRecipient(chat)
	if err != nil {
		return err
	}
	senderJID := parseJIDOrEmpty(sender)
	if senderJID.IsEmpty() {
		if strings.EqualFold(strings.TrimSpace(sender), "Me") && cli.Store != nil && cli.Store.ID != nil {
			senderJID = cli.Store.ID.ToNonAD()
		} else {
			senderJID = chatJID
		}
	}
	reactionMsg := cli.BuildReaction(chatJID, senderJID, types.MessageID(targetMsgID), emoji)
	// Fallback ensure key is populated cleanly when BuildReaction is used on self messages
	if reactionMsg.GetReactionMessage() != nil && reactionMsg.GetReactionMessage().GetKey() != nil {
		if strings.EqualFold(strings.TrimSpace(sender), "Me") {
			reactionMsg.GetReactionMessage().GetKey().FromMe = proto.Bool(true)
			reactionMsg.GetReactionMessage().GetKey().RemoteJID = proto.String(chatJID.String())
		}
	}
	if _, err := cli.SendMessage(context.Background(), chatJID, reactionMsg); err != nil {
		return fmt.Errorf("failed to send reaction: %w", err)
	}
	return nil
}

type waContactDTO struct {
	JID          string `json:"jid"`
	Name         string `json:"name"`
	Phone        string `json:"phone"`
	BusinessName string `json:"businessName"`
}

// GetContactsJSON returns all synced WhatsApp contacts as a JSON array string sorted by name.
// Purely reads local store without emitting any presence or read receipts.
func (c *Client) GetContactsJSON() string {
	cli := c.cli
	if cli == nil || cli.Store == nil || cli.Store.Contacts == nil {
		return "[]"
	}
	ctx := context.Background()
	rawContacts, err := cli.Store.Contacts.GetAllContacts(ctx)
	if err != nil || len(rawContacts) == 0 {
		return "[]"
	}

	seen := make(map[string]waContactDTO)
	for rawJID, info := range rawContacts {
		clean := rawJID.ToNonAD()
		if clean.IsEmpty() || isIgnoredSystemChat(clean, clean) || clean.Server == types.GroupServer {
			continue
		}
		resolved := c.resolvePhoneJID(ctx, clean)
		if resolved.Server != types.DefaultUserServer || resolved.User == "" {
			continue
		}
		jidStr := resolved.String()
		name := strings.TrimSpace(info.FullName)
		if name == "" {
			name = strings.TrimSpace(info.FirstName)
		}
		if name == "" {
			name = strings.TrimSpace(info.BusinessName)
		}
		if name == "" {
			name = strings.TrimSpace(info.PushName)
		}
		existing, ok := seen[jidStr]
		if !ok || (existing.Name == "" && name != "") {
			seen[jidStr] = waContactDTO{
				JID:          jidStr,
				Name:         name,
				Phone:        resolved.User,
				BusinessName: strings.TrimSpace(info.BusinessName),
			}
		}
	}

	list := make([]waContactDTO, 0, len(seen))
	for _, item := range seen {
		list = append(list, item)
	}
	sort.Slice(list, func(i, j int) bool {
		ni := strings.ToLower(list[i].Name)
		nj := strings.ToLower(list[j].Name)
		if ni == "" && nj != "" {
			return false
		}
		if ni != "" && nj == "" {
			return true
		}
		if ni != nj {
			return ni < nj
		}
		return list[i].Phone < list[j].Phone
	})

	bytes, err := json.Marshal(list)
	if err != nil {
		return "[]"
	}
	return string(bytes)
}

// DownloadProfilePicture fetches the WhatsApp profile or group photo via a read-only query
// and writes the image bytes to destPath. Returns "" with nil error if no photo is available.
func (c *Client) DownloadProfilePicture(jidStr string, destPath string, preview bool) (string, error) {
	cli := c.cli
	if cli == nil || !cli.IsConnected() {
		return "", errors.New("client is not connected")
	}
	if strings.TrimSpace(jidStr) == "" || strings.TrimSpace(destPath) == "" {
		return "", nil
	}
	jid := parseJIDOrEmpty(jidStr)
	if jid.IsEmpty() {
		return "", nil
	}
	clean := jid.ToNonAD()
	if isIgnoredSystemChat(clean, clean) {
		return "", nil
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()

	if clean.Server == types.HiddenUserServer {
		clean = c.resolvePhoneJID(ctx, clean)
	}

	picInfo, err := cli.GetProfilePictureInfo(ctx, clean, &whatsmeow.GetProfilePictureParams{
		Preview: preview,
	})
	if err != nil {
		if errors.Is(err, whatsmeow.ErrProfilePictureNotSet) || errors.Is(err, whatsmeow.ErrProfilePictureUnauthorized) {
			return "", nil
		}
		return "", err
	}
	if picInfo == nil || strings.TrimSpace(picInfo.URL) == "" {
		return "", nil
	}

	req, err := http.NewRequestWithContext(ctx, http.MethodGet, picInfo.URL, nil)
	if err != nil {
		return "", err
	}
	httpCli := newMediaHTTPClient()
	resp, err := httpCli.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("profile picture HTTP %d", resp.StatusCode)
	}
	data, err := io.ReadAll(io.LimitReader(resp.Body, 4*1024*1024))
	if err != nil || len(data) == 0 {
		return "", err
	}
	if dir := filepath.Dir(destPath); dir != "" && dir != "." {
		if err := os.MkdirAll(dir, 0o755); err != nil {
			return "", err
		}
	}
	if err := os.WriteFile(destPath, data, 0o644); err != nil {
		return "", err
	}
	return destPath, nil
}

// EditText replaces the content of a message we already sent (used for the
// "sedang berpikir..." placeholder that turns into the final answer).
//
// WhatsApp only allows edits for a limited window (whatsmeow exposes it as
// whatsmeow.EditWindow, 20 minutes), so callers must fall back to sending a new
// message when this returns an error.
func (c *Client) EditText(target string, messageID string, text string) error {
	cli := c.cli
	if cli == nil || !cli.IsConnected() {
		return errors.New("client is not connected")
	}
	if strings.TrimSpace(messageID) == "" {
		return errors.New("message ID cannot be empty")
	}
	if strings.TrimSpace(text) == "" {
		return errors.New("message text cannot be empty")
	}

	recipient, err := resolveRecipient(target)
	if err != nil {
		return err
	}

	edit := cli.BuildEdit(recipient, types.MessageID(messageID), &waE2E.Message{
		Conversation: proto.String(text),
	})
	if _, err := cli.SendMessage(context.Background(), recipient, edit); err != nil {
		return fmt.Errorf("failed to edit message: %w", err)
	}
	return nil
}

// MarkRead sends a read receipt (centang biru) for a single incoming message.
//
// chat must be the conversation JID and sender the author; for direct chats both are
// the same user JID. An empty or invalid sender is tolerated.
func (c *Client) MarkRead(chat string, sender string, messageID string) error {
	cli := c.cli
	if cli == nil || !cli.IsConnected() {
		return errors.New("client is not connected")
	}
	if strings.TrimSpace(messageID) == "" {
		return errors.New("message ID cannot be empty")
	}

	chatJID := parseJIDOrEmpty(chat)
	if chatJID.IsEmpty() {
		return fmt.Errorf("invalid chat JID: %q", chat)
	}

	err := cli.MarkRead(
		context.Background(),
		[]types.MessageID{types.MessageID(messageID)},
		time.Now(),
		chatJID,
		parseJIDOrEmpty(sender),
	)
	if err != nil {
		return fmt.Errorf("failed to mark message as read: %w", err)
	}
	return nil
}

// SetTyping shows or clears the "typing..." indicator in a chat. WhatsApp expires the
// state on its own, so long running work must re-send composing periodically.
func (c *Client) SetTyping(chat string, typing bool) error {
	cli := c.cli
	if cli == nil || !cli.IsConnected() {
		return errors.New("client is not connected")
	}

	chatJID := parseJIDOrEmpty(chat)
	if chatJID.IsEmpty() {
		return fmt.Errorf("invalid chat JID: %q", chat)
	}

	state := types.ChatPresencePaused
	if typing {
		state = types.ChatPresenceComposing
	}

	if err := cli.SendChatPresence(context.Background(), chatJID, state, types.ChatPresenceMediaText); err != nil {
		return fmt.Errorf("failed to update typing state: %w", err)
	}
	return nil
}

// Logout logs out the current session and resets session credentials.
func (c *Client) Logout() error {
	c.mu.Lock()
	defer c.mu.Unlock()

	if c.qrCancel != nil {
		c.qrCancel()
		c.qrCancel = nil
	}

	if c.cli == nil {
		return nil
	}

	err := c.cli.Logout(context.Background())
	if c.listener != nil {
		c.listener.OnConnectionStatus("Logged out")
	}

	// Logout deletes the device from the store, which makes the current whatsmeow
	// client unusable (its session stores are replaced with a NoopStore). Rebuild it
	// on a clean device so pairing can start again without restarting the app.
	if rebuildErr := c.rebuildLocked(); rebuildErr != nil && err == nil {
		err = rebuildErr
	}
	return err
}

// ResetSession unlinks the stored session without needing to be connected. Used by the
// "putuskan sesi" action so a device can be paired again from scratch.
func (c *Client) ResetSession() error {
	c.mu.Lock()
	defer c.mu.Unlock()

	if c.qrCancel != nil {
		c.qrCancel()
		c.qrCancel = nil
	}
	if c.cli == nil {
		return errors.New("client not initialized")
	}

	ctx := context.Background()
	var err error
	if c.cli.IsConnected() {
		// Ask WhatsApp to remove this companion device and wipe the local store.
		err = c.cli.Logout(ctx)
	} else {
		// Offline: drop the local device record so the next Connect() uses QR.
		err = c.cli.Store.Delete(ctx)
	}

	if rebuildErr := c.rebuildLocked(); rebuildErr != nil && err == nil {
		err = rebuildErr
	}

	if c.listener != nil {
		c.listener.OnConnectionStatus("Logged out")
	}
	return err
}

// rebuildLocked opens a fresh device (and whatsmeow client) inside the same SQLite
// database. Callers must hold c.mu.
func (c *Client) rebuildLocked() error {
	if c.cli != nil {
		c.cli.Disconnect()
	}
	if c.container != nil {
		_ = c.container.Close()
	}
	if c.db != nil {
		_ = c.db.Close()
	}

	db, container, device, err := initStore(c.dbPath, c.logger)
	if err != nil {
		return err
	}

	cli := whatsmeow.NewClient(device, c.logger)
	cli.SetMediaHTTPClient(newMediaHTTPClient())
	cli.AddEventHandler(func(rawEvt interface{}) {
		c.handleEvent(rawEvt)
	})

	c.db = db
	c.container = container
	c.cli = cli
	c.cacheMu.Lock()
	c.nameCache = make(map[string]string)
	c.phoneCache = make(map[string]string)
	c.bioCache = make(map[string]string)
	c.bioFetched = make(map[string]bool)
	c.cacheMu.Unlock()
	return nil
}

// Close closes the underlying SQLite database connection.
func (c *Client) Close() {
	c.Disconnect()

	if c.container != nil {
		_ = c.container.Close()
	}
	if c.db != nil {
		_ = c.db.Close()
	}
}
