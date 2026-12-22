"""Browser sign-out endpoint that ends the Keycloak session."""

from urllib.parse import urlencode

from fastapi import APIRouter, HTTPException, Query, status
from fastapi.responses import RedirectResponse

from muninn.config import service_settings

router = APIRouter(tags=["auth"])


@router.get("/logout", include_in_schema=False)
def logout(
    post_logout_redirect_uri: str | None = Query(default=None, max_length=2048),
) -> RedirectResponse:
    """Redirect the browser to the Keycloak end-session endpoint.

    Keycloak only honors a post-logout redirect URI registered on the client, so the
    caller-supplied value cannot send the browser to an arbitrary site.
    """
    if service_settings.oidc_issuer_url is None:
        raise HTTPException(status_code=status.HTTP_503_SERVICE_UNAVAILABLE, detail="Sign-out is not configured.")
    query = {"client_id": service_settings.oidc_client_id}
    if post_logout_redirect_uri:
        query["post_logout_redirect_uri"] = post_logout_redirect_uri
    issuer = str(service_settings.oidc_issuer_url).rstrip("/")
    return RedirectResponse(f"{issuer}/protocol/openid-connect/logout?{urlencode(query)}", status_code=302)
