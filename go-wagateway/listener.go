package wagateway

// WaEventListener defines the callback interface called from Go into Kotlin/Android.
// Only gomobile-safe types (string, bool, int64) cross the Go <-> Kotlin boundary.
type WaEventListener interface {
	// OnQRCode is called every time WhatsApp issues a new pairing QR code.
	OnQRCode(code string)

	// OnPairingCode is called when an 8 digit phone pairing code is available.
	OnPairingCode(code string)

	// OnConnectionStatus is called with a human readable connection state, e.g.
	// "Connecting", "Waiting for QR", "Connected", "Disconnected", "Logged out".
	OnConnectionStatus(status string)

	// OnMessage is called for every incoming text message that is NOT sent by
	// this device.
	//
	//	sender         - the author of the message (group participant inside a group chat)
	//	chat           - the conversation JID; use this when replying
	//	isGroup        - true when the message came from a group conversation
	//	text           - plain text content
	//	messageID      - WhatsApp message ID (Info.ID)
	//	timestamp      - unix timestamp in seconds
	//	replyToID      - quoted stanza ID when this message is a reply, otherwise ""
	//	replyToSender  - quoted participant label/JID when present, otherwise ""
	//	replyToPreview - quoted message preview snippet when present, otherwise ""
	OnMessage(sender string, chat string, isGroup bool, text string, messageID string, timestamp int64, replyToID string, replyToSender string, replyToPreview string)

	// OnMedia is called for every incoming media message (image, audio, video,
	// document, sticker) that is NOT sent by this device.
	//
	//	mediaType      - "image", "audio", "video", "document", or "sticker"
	//	mimetype       - e.g. "image/jpeg", "audio/ogg; codecs=opus", "image/webp"
	//	caption        - user caption when present (image/video/document), otherwise ""
	//	filename       - document file name when present, otherwise ""
	//	messageID      - WhatsApp message ID (Info.ID)
	//	timestamp      - unix timestamp in seconds
	//	isViewOnce     - true if wrapped as WhatsApp View-Once ("sekali lihat") media
	//	replyToID      - quoted stanza ID when this media is a reply, otherwise ""
	//	replyToSender  - quoted participant label/JID when present, otherwise ""
	//	replyToPreview - quoted message preview snippet when present, otherwise ""
	//	payload        - marshalled protobuf of the unwrapped media message
	OnMedia(sender string, chat string, isGroup bool, mediaType string, mimetype string, caption string, filename string, messageID string, timestamp int64, isViewOnce bool, replyToID string, replyToSender string, replyToPreview string, payload []byte)

	// OnMessageRevoked is called when a message is deleted/revoked ("Delete for Everyone").
	OnMessageRevoked(chat string, sender string, targetMessageID string, isFromMe bool, timestamp int64)

	// OnMessageEdited is called when a previously sent message is edited.
	OnMessageEdited(chat string, sender string, targetMessageID string, newText string, isFromMe bool, timestamp int64)

	// OnReaction is called when a reaction emoji is added or removed (emoji == "").
	OnReaction(chat string, sender string, targetMessageID string, emoji string, isFromMe bool, timestamp int64)

	// OnCallEvent is called for incoming voice/video calls and call termination notices.
	//	status - "incoming", "missed", or "ended"
	OnCallEvent(caller string, chat string, isVideo bool, isGroup bool, status string, callID string, timestamp int64)
}
