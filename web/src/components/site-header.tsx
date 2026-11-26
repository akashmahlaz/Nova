import { RefreshCw, Search } from 'lucide-react'
import {
  Breadcrumb,
  BreadcrumbItem,
  BreadcrumbList,
  BreadcrumbPage,
  BreadcrumbSeparator,
} from '@/components/ui/breadcrumb'
import { Button } from '@/components/ui/button'
import { Separator } from '@/components/ui/separator'
import { SidebarTrigger } from '@/components/ui/sidebar'

export function SiteHeader({
  groupLabel,
  pageLabel,
  onOpenSearch,
  onRefresh,
  refreshing,
  themeSwitch,
}: {
  groupLabel?: string
  pageLabel: string
  onOpenSearch: () => void
  onRefresh: () => void
  refreshing?: boolean
  themeSwitch?: React.ReactNode
}) {
  return (
    <header className="flex h-14 shrink-0 items-center gap-2 border-b bg-background/95 px-4 backdrop-blur-sm lg:px-6">
      <div className="flex w-full items-center gap-2">
        <SidebarTrigger className="-ml-1" />
        <Separator orientation="vertical" className="mx-1 data-[orientation=vertical]:h-4" />
        <Breadcrumb>
          <BreadcrumbList>
            {groupLabel && (
              <>
                <BreadcrumbItem className="hidden md:block">
                  <span className="text-muted-foreground">{groupLabel}</span>
                </BreadcrumbItem>
                <BreadcrumbSeparator className="hidden md:block" />
              </>
            )}
            <BreadcrumbItem>
              <BreadcrumbPage className="font-medium">{pageLabel}</BreadcrumbPage>
            </BreadcrumbItem>
          </BreadcrumbList>
        </Breadcrumb>

        <div className="ml-auto flex items-center gap-2">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={onOpenSearch}
            className="hidden h-8 w-64 justify-between text-muted-foreground md:flex"
          >
            <span className="flex items-center gap-2">
              <Search className="size-3.5" />
              <span>Search people, cars, trips</span>
            </span>
            <kbd className="rounded border bg-muted px-1.5 font-mono text-[11px]">⌘K</kbd>
          </Button>
          <Button
            type="button"
            variant="outline"
            size="icon"
            className="h-8 w-8 md:hidden"
            onClick={onOpenSearch}
            aria-label="Search"
          >
            <Search className="size-4" />
          </Button>
          <Button
            type="button"
            variant="outline"
            size="icon"
            className="h-8 w-8"
            onClick={onRefresh}
            aria-label="Refresh data"
          >
            <RefreshCw className={`size-4 ${refreshing ? 'animate-spin' : ''}`} />
          </Button>
          {themeSwitch}
        </div>
      </div>
    </header>
  )
}
