import Foundation

/// Some broadcasters hand out signed stream links that expire after a few hours, so the lineup
/// stores a stable ID instead and the link is fetched fresh at tune time.
///
/// `tvp:<videoId>`: TVP (Poland), via TVP's public tokenizer API.
enum StreamResolver {
    private struct TVPResponse: Decodable {
        struct Format: Decodable {
            let mimeType: String?
            let url: String?
        }
        let status: String?
        let url: String?
        let formats: [Format]?
    }

    static func resolve(_ stream: String) async throws -> URL {
        guard stream.hasPrefix("tvp:") else {
            guard let url = URL(string: stream) else { throw URLError(.badURL) }
            return url
        }
        let id = stream.dropFirst("tvp:".count)
        guard let api = URL(string: "https://api.tvp.pl/tokenizer/token/\(id)") else { throw URLError(.badURL) }
        let (data, _) = try await URLSession.shared.data(for: URLRequest(url: api, timeoutInterval: 10))
        let response = try JSONDecoder().decode(TVPResponse.self, from: data)
        let hls = response.formats?.first { $0.mimeType == "application/x-mpegurl" }?.url
        guard response.status == "OK", let link = hls ?? response.url, let url = URL(string: link) else {
            throw URLError(.resourceUnavailable)
        }
        return url
    }
}
