const { randomBytes, createHash } = require("node:crypto");

const THEMES = new Set(["gold", "cream", "night"]);
const FONTS = new Set(["classic", "modern"]);
const OCCASIONS = new Set(["christmas", "birthday", "graduation", "valentines", "celebration"]);
const PUBLIC_FIELDS = "id,sender_name,recipient_name,message,occasion,theme,font,created_at";

function send(res, status, body) {
  res.status(status).setHeader("Cache-Control", "no-store");
  return res.json(body);
}

function clean(value, max) {
  if (typeof value !== "string") return null;
  const result = value.trim();
  if (!result || result.length > max || /[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/.test(result)) return null;
  return result;
}

function config() {
  const url = process.env.SUPABASE_URL;
  const key = process.env.SUPABASE_SERVICE_ROLE_KEY;
  if (!url || !key) throw new Error("Server database configuration is missing.");
  return { url: url.replace(/\/+$/, ""), key };
}

async function supabase(path, options = {}) {
  const { url, key } = config();
  const response = await fetch(url + "/rest/v1/" + path, {
    ...options,
    headers: {
      apikey: key,
      Authorization: "Bearer " + key,
      "Content-Type": "application/json",
      ...(options.headers || {})
    }
  });
  const text = await response.text();
  if (!response.ok) {
    const error = new Error("Database request failed.");
    error.status = response.status;
    throw error;
  }
  return text ? JSON.parse(text) : null;
}

module.exports = async function handler(req, res) {
  try {
    if (req.method === "POST") {
      const body = req.body && typeof req.body === "object" ? req.body : {};
      const sender = clean(body.senderName, 40);
      const recipient = clean(body.recipientName, 40);
      const message = clean(body.message, 360);
      const occasion = body.occasion || "christmas";
      const theme = body.theme || "gold";
      const font = body.font || "classic";

      if (!sender || !recipient || !message ||
          !OCCASIONS.has(occasion) || !THEMES.has(theme) || !FONTS.has(font)) {
        return send(res, 400, { error: "Please check the names, message and design choices." });
      }

      const id = randomBytes(16).toString("hex");
      const deleteToken = randomBytes(32).toString("hex");
      const deleteTokenHash = createHash("sha256").update(deleteToken).digest("hex");

      await supabase("surprises", {
        method: "POST",
        headers: { Prefer: "return=minimal" },
        body: JSON.stringify({
          id,
          sender_name: sender,
          recipient_name: recipient,
          message,
          occasion,
          theme,
          font,
          delete_token_hash: deleteTokenHash
        })
      });

      return send(res, 201, {
        id,
        deleteToken,
        url: "/surprise/view.html?id=" + id
      });
    }

    if (req.method === "GET") {
      const id = typeof req.query.id === "string" ? req.query.id : "";
      if (!/^[a-f0-9]{32}$/.test(id)) return send(res, 400, { error: "Invalid surprise link." });

      const rows = await supabase(
        "surprises?id=eq." + encodeURIComponent(id) +
        "&deleted_at=is.null&select=" + PUBLIC_FIELDS + "&limit=1"
      );
      if (!rows || !rows.length) return send(res, 404, { error: "This surprise could not be found." });
      return send(res, 200, { surprise: rows[0] });
    }

    if (req.method === "DELETE") {
      const id = typeof req.query.id === "string" ? req.query.id : "";
      const token = req.headers["x-surprise-delete-token"];
      if (!/^[a-f0-9]{32}$/.test(id) || typeof token !== "string" || !/^[a-f0-9]{64}$/.test(token)) {
        return send(res, 400, { error: "A valid deletion link is required." });
      }
      const hash = createHash("sha256").update(token).digest("hex");
      const rows = await supabase(
        "surprises?id=eq." + encodeURIComponent(id) +
        "&delete_token_hash=eq." + hash + "&deleted_at=is.null&select=id",
        { method: "PATCH", headers: { Prefer: "return=representation" }, body: JSON.stringify({ deleted_at: new Date().toISOString() }) }
      );
      if (!rows || !rows.length) return send(res, 404, { error: "The surprise was not found or the deletion token is invalid." });
      return send(res, 200, { deleted: true });
    }

    res.setHeader("Allow", "GET, POST, DELETE");
    return send(res, 405, { error: "Method not allowed." });
  } catch (error) {
    console.error("Surprise API error:", error.message);
    return send(res, 500, { error: "The surprise service is temporarily unavailable." });
  }
};
