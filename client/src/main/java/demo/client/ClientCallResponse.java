package demo.client;

public record ClientCallResponse(
  String mode,
  String url,
  String token,
  String response
) {}
