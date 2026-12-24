/** An error the app is meant to see: HTTP status, a machine code, and a message in plain words. */
export class HttpError extends Error {
  constructor(status, code, message, extra = {}) {
    super(message);
    this.status = status;
    this.code = code;
    this.extra = extra;
  }
}
