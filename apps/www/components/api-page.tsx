"use client"

import { createOpenAPIPage } from "fumadocs-openapi/ui"

/**
 * The page of an operation of the API. It has no playground: the site is files, with nothing
 * to send a request to, and a Postfly lets in only those who signed in to it.
 */
export const OpenAPIPage = createOpenAPIPage({ playground: { enabled: false } })
