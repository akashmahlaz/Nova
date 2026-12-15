#!/usr/bin/env ruby
# Prints the highest versionCode Play has ever accepted for an app, so the next build can use
# max + 1 (Play requires a strictly increasing versionCode per app, across all tracks).
#
#   ruby .github/scripts/play_version_code.rb <package_name> <service-account.json>
#
# Exit codes: 0 = printed a number (0 when the app has no uploads yet),
#             2 = the service account has no access to this app (caller can fall back),
#             1 = anything else.
# Pure stdlib (OpenSSL + Net::HTTP): no gems needed on the runner.

require "openssl"
require "json"
require "base64"
require "net/http"
require "uri"
require "time"

SCOPE = "https://www.googleapis.com/auth/androidpublisher"
API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"

package, key_path = ARGV
abort "usage: #{$0} <package_name> <service-account.json>" unless package && key_path

def b64(bytes)
  Base64.urlsafe_encode64(bytes, padding: false)
end

def access_token(key_path)
  sa = JSON.parse(File.read(key_path))
  now = Time.now.to_i
  header = b64({ alg: "RS256", typ: "JWT" }.to_json)
  claims = b64({
    iss: sa.fetch("client_email"),
    scope: SCOPE,
    aud: sa.fetch("token_uri"),
    iat: now,
    exp: now + 3600,
  }.to_json)
  signing_input = "#{header}.#{claims}"
  key = OpenSSL::PKey::RSA.new(sa.fetch("private_key"))
  jwt = "#{signing_input}.#{b64(key.sign(OpenSSL::Digest::SHA256.new, signing_input))}"

  uri = URI(sa.fetch("token_uri"))
  res = Net::HTTP.post_form(uri, {
    "grant_type" => "urn:ietf:params:oauth:grant-type:jwt-bearer",
    "assertion" => jwt,
  })
  abort "token exchange failed: HTTP #{res.code}" unless res.code == "200"
  JSON.parse(res.body).fetch("access_token")
end

def request(method, url, token)
  uri = URI(url)
  req = case method
        when :post then Net::HTTP::Post.new(uri)
        when :get then Net::HTTP::Get.new(uri)
        when :delete then Net::HTTP::Delete.new(uri)
        end
  req["Authorization"] = "Bearer #{token}"
  req["Content-Type"] = "application/json"
  req.body = "{}" if method == :post
  Net::HTTP.start(uri.host, uri.port, use_ssl: true) { |http| http.request(req) }
end

begin
  token = access_token(key_path)
  base = "#{API}/#{package}"
  edit_res = request(:post, "#{base}/edits", token)
  unless edit_res.code == "200"
    if %w[401 403].include?(edit_res.code)
      warn "no access to #{package}: HTTP #{edit_res.code}"
      exit 2
    end
    abort "create edit failed: HTTP #{edit_res.code} #{edit_res.body}"
  end
  edit_id = JSON.parse(edit_res.body).fetch("id")

  bundles = request(:get, "#{base}/edits/#{edit_id}/bundles", token)
  abort "list bundles failed: HTTP #{bundles.code}" unless bundles.code == "200"
  codes = JSON.parse(bundles.body).fetch("bundles", []).filter_map { |b| b["versionCode"] }
  puts(codes.max || 0)
  request(:delete, "#{base}/edits/#{edit_id}", token)
  exit 0
rescue StandardError => e
  warn "error: #{e.message}"
  exit 1
end
