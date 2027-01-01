"use client"

import { useQueryClient } from "@tanstack/react-query"
import { useId, useState } from "react"

import { Button } from "@workspace/ui/components/button"
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@workspace/ui/components/dialog"
import {
  Field,
  FieldContent,
  FieldDescription,
  FieldError,
  FieldLabel,
  FieldLegend,
  FieldSet,
  FieldTitle,
} from "@workspace/ui/components/field"
import { Input } from "@workspace/ui/components/input"
import { RadioGroup, RadioGroupItem } from "@workspace/ui/components/radio-group"

import { CodeBlock } from "@/components/code-block"
import { SubmitButton } from "@/components/submit-button"
import { fieldOf, messageOf } from "@/lib/api/errors"
import { $api } from "@/lib/api/query"
import { AGENT_ACCESS, KEY_VARIABLE } from "@/lib/settings/agents"
import { ACCESS, DEFAULT_ACCESS, headerOf, scopesOf } from "@/lib/settings/keys"

/** What the form says, for a key of a program or of an AI agent. */
const WORDS = {
  program: {
    button: "Create API key",
    title: "Create an API key",
    description:
      "Postfly makes a key and shows it once. A program that sends it can do what you choose here, and no key can manage the keys.",
    placeholder: "deploy script",
    access: ACCESS,
    sender: "A program",
    keep: (name: string) => `Copy it now and keep it where ${name} can read it.`,
  },
  agent: {
    button: "Create a key for an agent",
    title: "Create a key for an agent",
    description:
      "Postfly makes a key and shows it once. The agent sends it to the MCP server, and sees the tools of what you choose here.",
    placeholder: "Claude Code",
    access: AGENT_ACCESS,
    sender: "The agent",
    keep: (name: string) => `Copy it now and keep it where ${name} runs, as ${KEY_VARIABLE}.`,
  },
}

/**
 * The button that creates an API key, and the form that names it and says what it may do. The
 * answer is the one place where the API shows a key. It is on the screen until the question is
 * closed, and kept nowhere after that.
 *
 * @param forAnAgent whether the key is for an AI agent, which the form says in its words
 */
export function CreateKey({ forAnAgent = false }: { forAnAgent?: boolean }) {
  const words = forAnAgent ? WORDS.agent : WORDS.program
  const id = useId()
  const client = useQueryClient()
  const [open, setOpen] = useState(false)
  const [name, setName] = useState("")
  const [access, setAccess] = useState(DEFAULT_ACCESS)
  const create = $api.useMutation("post", "/api/api-keys", {
    // Not kept after the question is closed: the answer has the key.
    gcTime: 0,
    // The list never has the key itself.
    onSuccess: () => void client.invalidateQueries({ queryKey: ["get", "/api/api-keys"] }),
  })
  const created = create.data
  const refused = create.isError ? messageOf(create.error) : undefined
  const atName = create.isError && fieldOf(create.error) === "name"
  const atScopes = create.isError && fieldOf(create.error) === "scopes"

  return (
    <Dialog
      open={open}
      // A click next to the question must not lose a key that is shown only now.
      disablePointerDismissal
      onOpenChange={(next) => {
        setOpen(next)
        // A new question starts with an empty form and without the answer to the last one, and
        // a closed one keeps nothing.
        setName("")
        setAccess(DEFAULT_ACCESS)
        create.reset()
      }}
    >
      <DialogTrigger render={<Button />}>{words.button}</DialogTrigger>
      {created === undefined ? (
        <DialogContent className="sm:max-w-md">
          <form
            className="grid gap-4"
            onSubmit={(event) => {
              event.preventDefault()
              create.mutate({ body: { name, scopes: scopesOf(access) } })
            }}
          >
            <DialogHeader>
              <DialogTitle>{words.title}</DialogTitle>
              <DialogDescription>{words.description}</DialogDescription>
            </DialogHeader>
            <Field data-invalid={atName || undefined}>
              <FieldLabel htmlFor={`${id}-name`}>Name</FieldLabel>
              <Input
                id={`${id}-name`}
                value={name}
                onChange={(event) => setName(event.target.value)}
                placeholder={words.placeholder}
                aria-invalid={atName || undefined}
              />
              <FieldError>{atName ? refused : undefined}</FieldError>
            </Field>
            <FieldSet data-invalid={atScopes || undefined}>
              <FieldLegend id={`${id}-access`} variant="label">
                What it may do
              </FieldLegend>
              <RadioGroup
                aria-labelledby={`${id}-access`}
                value={access}
                onValueChange={(next) => {
                  if (typeof next === "string") {
                    setAccess(next)
                  }
                }}
              >
                {words.access.map((choice) => (
                  <FieldLabel key={choice.value} htmlFor={`${id}-${choice.value}`}>
                    <Field orientation="horizontal">
                      <RadioGroupItem
                        value={choice.value}
                        id={`${id}-${choice.value}`}
                        aria-invalid={atScopes || undefined}
                      />
                      <FieldContent>
                        <FieldTitle>{choice.label}</FieldTitle>
                        <FieldDescription>{choice.description}</FieldDescription>
                      </FieldContent>
                    </Field>
                  </FieldLabel>
                ))}
              </RadioGroup>
              <FieldError>{atScopes ? refused : undefined}</FieldError>
            </FieldSet>
            {/* What the API says about something that no field stands for. */}
            {refused !== undefined && !atName && !atScopes ? (
              <FieldError>{refused}</FieldError>
            ) : null}
            <DialogFooter>
              <DialogClose render={<Button type="button" variant="outline" />}>Cancel</DialogClose>
              <SubmitButton busy={create.isPending}>Create key</SubmitButton>
            </DialogFooter>
          </form>
        </DialogContent>
      ) : (
        <DialogContent className="sm:max-w-md" showCloseButton={false}>
          <DialogHeader>
            <DialogTitle>The new API key</DialogTitle>
            <DialogDescription>
              {words.keep(created.name)} Postfly does not show it again.
            </DialogDescription>
          </DialogHeader>
          <CodeBlock label="The new API key" what="the key" text={created.key} wrapped />
          <p className="text-sm text-muted-foreground">
            {words.sender} sends it with every request, in the header{" "}
            <code className="font-mono text-xs">{headerOf("<key>")}</code>.
          </p>
          <DialogFooter>
            <DialogClose render={<Button />}>Done</DialogClose>
          </DialogFooter>
        </DialogContent>
      )}
    </Dialog>
  )
}
