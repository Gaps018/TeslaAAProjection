import initialize from "/h264bsd.mjs";

const FLAG_KEYFRAME = 0x01;

let wasmModule = null;
let decoder = null;
let ready = false;
let initFailed = false;
let picId = 0;

let cachedConfigBytes = null;
let waitForIdr = true;
let hasDecodedAnyFrame = false;
let errorCount = 0;

const MAX_PENDING_DELTAS = 10;
let pendingQueue = [];
let processing = false;

// Single-slot frame handoff + zero-GC YUV ArrayBuffer recycling with main thread.
let mainReadyForFrame = true;
let pendingPicture = null;
let recycledBuffer = null;

function startsWithSpsNal(annexB) {
    if (annexB.length >= 5 && annexB[0] === 0 && annexB[1] === 0 && annexB[2] === 0 && annexB[3] === 1) {
        return (annexB[4] & 0x1f) === 7;
    }
    if (annexB.length >= 4 && annexB[0] === 0 && annexB[1] === 0 && annexB[2] === 1) {
        return (annexB[3] & 0x1f) === 7;
    }
    return false;
}

function concatUint8Arrays(first, second) {
    const out = new Uint8Array(first.length + second.length);
    out.set(first, 0);
    out.set(second, first.length);
    return out;
}

function acquireOutputBuffer(byteLength) {
    if (recycledBuffer && recycledBuffer.byteLength === byteLength) {
        const reused = recycledBuffer;
        recycledBuffer = null;
        return new Uint8Array(reused);
    }
    if (pendingPicture && pendingPicture.bytes && pendingPicture.bytes.byteLength === byteLength) {
        return pendingPicture.bytes;
    }
    return new Uint8Array(byteLength);
}

function copyPictureForTransfer(picture) {
    if (!picture || !picture.bytes || !picture.info) return null;
    const info = picture.info;
    const crop = info.cropParams
        ? {
              cropLeftOffset: info.cropParams.cropLeftOffset || 0,
              cropTopOffset: info.cropParams.cropTopOffset || 0,
              cropOutWidth: info.cropParams.cropOutWidth || info.picWidth,
              cropOutHeight: info.cropParams.cropOutHeight || info.picHeight
          }
        : null;
    // IMPORTANT: h264bsd reuses internal WASM heap memory on next decode(); copy strictly into a standalone ArrayBuffer.
    const copiedBytes = acquireOutputBuffer(picture.bytes.length);
    copiedBytes.set(picture.bytes);
    return {
        info: {
            picWidth: info.picWidth,
            picHeight: info.picHeight,
            croppingFlag: info.croppingFlag ? 1 : 0,
            cropParams: crop
        },
        bytes: copiedBytes
    };
}

function flushLatestPictureToMain() {
    if (!mainReadyForFrame || !pendingPicture) return;
    const next = pendingPicture;
    pendingPicture = null;
    mainReadyForFrame = false;
    self.postMessage(
        {
            type: "frame",
            info: next.info,
            buffer: next.bytes.buffer
        },
        [next.bytes.buffer]
    );
}

function recordDecodedPicture(picture) {
    if (!picture) return;
    const copied = copyPictureForTransfer(picture);
    if (!copied) return;
    hasDecodedAnyFrame = true;
    errorCount = 0;
    pendingPicture = copied;
    flushLatestPictureToMain();
}

function feedBytes(chunkBytes) {
    if (!decoder || !wasmModule || !chunkBytes || chunkBytes.length === 0) return;
    const resultCodes = wasmModule.DecodeResultCode || { Error: 3, ParamSetError: 4, MemoryError: 5 };
    let offset = 0;
    let guard = 0;
    while (offset < chunkBytes.length && guard < 128) {
        guard++;
        const slice = offset === 0 ? chunkBytes : chunkBytes.subarray(offset);
        let res;
        try {
            res = decoder.decode(slice, picId++);
        } catch (err) {
            errorCount++;
            break;
        }
        if (!res) break;
        if (res.picture) {
            recordDecodedPicture(res.picture);
            const extra = res.extraPictureCount || 0;
            for (let i = 0; i < extra; i++) {
                const nextPic = decoder.getNextPicture();
                if (nextPic) recordDecodedPicture(nextPic);
            }
        }
        if (
            res.code === resultCodes.Error ||
            res.code === resultCodes.ParamSetError ||
            res.code === resultCodes.MemoryError
        ) {
            errorCount++;
        }
        const consumed = typeof res.read === "number" ? res.read : 0;
        if (consumed <= 0) break;
        offset += consumed;
    }
}

function resetDecoderState() {
    pendingQueue = [];
    pendingPicture = null;
    waitForIdr = true;
    hasDecodedAnyFrame = false;
    errorCount = 0;
    picId = 0;
    if (decoder) {
        try {
            decoder.delete();
        } catch (_) {}
        decoder = null;
    }
    if (wasmModule && ready && !initFailed) {
        try {
            decoder = new wasmModule.Decoder();
            if (cachedConfigBytes) {
                feedBytes(cachedConfigBytes);
            }
        } catch (_) {
            decoder = null;
        }
    }
}

function drainQueue() {
    if (processing || !ready || !decoder) return;
    processing = true;
    try {
        while (pendingQueue.length > 0) {
            const item = pendingQueue.shift();
            const isKey = (item.flags & FLAG_KEYFRAME) !== 0;
            const nalPayload = item.bytes;

            if (waitForIdr && !isKey) {
                self.postMessage({ type: "dropped" });
                continue;
            }

            let chunkBytes = nalPayload;
            if (isKey) {
                if (!startsWithSpsNal(nalPayload)) {
                    if (!cachedConfigBytes) {
                        self.postMessage({ type: "need_keyframe" });
                        continue;
                    }
                    chunkBytes = concatUint8Arrays(cachedConfigBytes, nalPayload);
                }
                waitForIdr = false;
                self.postMessage({ type: "keyframe_ok" });
            }

            feedBytes(chunkBytes);

            if (!hasDecodedAnyFrame && errorCount >= 8) {
                self.postMessage({ type: "unsupported" });
                break;
            } else if (errorCount >= 16) {
                errorCount = 0;
                waitForIdr = true;
                pendingQueue = [];
                self.postMessage({ type: "need_keyframe" });
                break;
            }
        }
    } finally {
        processing = false;
    }
}

const initPromise = initialize({
    locateFile: (p) => `/${p}`
})
    .then((mod) => {
        wasmModule = mod;
        decoder = new wasmModule.Decoder();
        ready = true;
        if (cachedConfigBytes) {
            feedBytes(cachedConfigBytes);
        }
        self.postMessage({ type: "worker_ready" });
        drainQueue();
    })
    .catch((err) => {
        initFailed = true;
        ready = false;
        self.postMessage({ type: "init_error", message: String(err && err.message ? err.message : err) });
    });

self.onmessage = async (event) => {
    const msg = event.data;
    if (!msg || !msg.type) return;

    if (msg.type === "ready") {
        if (msg.buffer && msg.buffer.byteLength > 0) {
            recycledBuffer = msg.buffer;
        }
        mainReadyForFrame = true;
        flushLatestPictureToMain();
        return;
    }

    if (msg.type === "config") {
        cachedConfigBytes = new Uint8Array(msg.buffer);
        if (ready && decoder) {
            feedBytes(cachedConfigBytes);
        }
        return;
    }

    if (msg.type === "reset") {
        resetDecoderState();
        return;
    }

    if (msg.type === "dispose") {
        pendingQueue = [];
        pendingPicture = null;
        recycledBuffer = null;
        if (decoder) {
            try {
                decoder.delete();
            } catch (_) {}
            decoder = null;
        }
        return;
    }

    if (msg.type === "nal") {
        try {
            if (initFailed) return;
            const isKey = (msg.flags & FLAG_KEYFRAME) !== 0;
            const bytes = new Uint8Array(msg.buffer);

            if (isKey) {
                pendingQueue = [{ flags: msg.flags, bytes }];
            } else {
                if (waitForIdr) {
                    self.postMessage({ type: "dropped" });
                    self.postMessage({ type: "need_keyframe" });
                    return;
                }
                if (pendingQueue.length >= MAX_PENDING_DELTAS) {
                    pendingQueue = [];
                    waitForIdr = true;
                    self.postMessage({ type: "dropped" });
                    self.postMessage({ type: "need_keyframe" });
                    return;
                }
                pendingQueue.push({ flags: msg.flags, bytes });
            }

            if (!ready) {
                await initPromise;
            }
            drainQueue();
        } finally {
            // Always signal completion so main thread tracks true Worker IPC mailbox depth and paces AA MEDIA_ACK.
            self.postMessage({ type: "nal_done" });
        }
    }
};
