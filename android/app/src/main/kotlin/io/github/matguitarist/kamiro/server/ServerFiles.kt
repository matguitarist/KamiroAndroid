package io.github.matguitarist.kamiro.server

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msdtyp.FileTime as ServerTime
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileAllInformation
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2CreateOptions
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.share.DiskShare
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.nio.channels.SeekableByteChannel
import java.nio.file.AccessDeniedException
import java.nio.file.AccessMode
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.DirectoryStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileStore
import java.nio.file.FileSystem
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.PathMatcher
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.WatchService
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.FileAttributeView
import java.nio.file.attribute.FileStoreAttributeView
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.UserPrincipalLookupService
import java.nio.file.spi.FileSystemProvider
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap

/** What a server says of an item. */
internal class ServerFacts(
    private val isFolder: Boolean, private val size: Long, private val modified: FileTime, private val created: FileTime = modified, private val id: Long = 0,
) : BasicFileAttributes {
    /** When it was said, on the phone's clock. */
    val at: Long = System.nanoTime()

    override fun isDirectory() = isFolder
    override fun isRegularFile() = !isFolder
    override fun isSymbolicLink() = false
    override fun isOther() = false
    override fun size() = size
    override fun lastModifiedTime() = modified
    override fun lastAccessTime() = modified
    override fun creationTime() = created
    override fun fileKey(): Any? = id.takeIf { it != 0L }
}

/** The servers Kamiro knows, as Java's own files see them. */
object ServerFiles : FileSystemProvider() {
    /** Where a server is, by its name in paths; null when it isn't known. */
    @Volatile
    var accounts: (host: String) -> Account? = { null }

    private val links = ConcurrentHashMap<String, ServerLink>()

    /** The line to a server, the same one for everybody. */
    fun link(host: String): ServerLink {
        val account = accounts(host) ?: throw ServerTrouble(Trouble.Unknown, "No server is called $host")
        var old: ServerLink? = null
        val link = checkNotNull(links.compute(host) { _, now -> if (now?.account == account) now else ServerLink(account).also { old = now } })
        old?.close()
        return link
    }

    /** Lets go of every server: the network changed, and old lines would only be found dead later. */
    fun hangUp() = links.values.forEach(ServerLink::close)

    private fun server(path: Path): ServerPath = path as? ServerPath ?: throw java.nio.file.ProviderMismatchException()
    private fun link(path: ServerPath): ServerLink = link(checkNotNull(path.host) { "Not a whole path: $path" })

    private fun <T> inShare(path: ServerPath, again: Boolean = true, act: (DiskShare) -> T): T {
        if (path.share == null) throw AccessDeniedException(path.toString())
        return link(path).inShare(path, again, act)
    }

    // Reading

    override fun newDirectoryStream(dir: Path, filter: DirectoryStream.Filter<in Path>): DirectoryStream<Path> {
        val folder = server(dir)
        val children: List<Path> = if (folder.share == null) {
            link(folder).shares().map { name -> child(folder, name, ServerFacts(true, 0, FileTime.fromMillis(0))) }
        } else {
            inShare(folder) { share -> share.list(folder.inShare) }.filter { it.fileName != "." && it.fileName != ".." && '/' !in it.fileName }
                .map { child(folder, it.fileName, facts(it)) }
        }
        val kept = children.filter(filter::accept)
        return object : DirectoryStream<Path> {
            override fun iterator(): MutableIterator<Path> = kept.toMutableList().iterator()
            override fun close() = Unit
        }
    }

    private fun child(folder: ServerPath, name: String, facts: ServerFacts) = (folder.resolve(name) as ServerPath).also { it.listed = facts }

    private fun facts(about: FileIdBothDirectoryInformation): ServerFacts {
        val isFolder = about.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
        return ServerFacts(isFolder, if (isFolder) 0 else about.endOfFile, time(about.lastWriteTime), time(about.creationTime), about.fileId)
    }

    private fun facts(about: FileAllInformation): ServerFacts = with(about) {
        val isFolder = standardInformation.isDirectory
        ServerFacts(
            isFolder, if (isFolder) 0 else standardInformation.endOfFile, time(basicInformation.lastWriteTime), time(basicInformation.creationTime),
            internalInformation.indexNumber,
        )
    }

    private fun time(of: ServerTime): FileTime = FileTime.from(of.toInstant())

    internal fun facts(path: ServerPath): ServerFacts {
        // Said when its folder was listed, a moment ago. Good once: whoever asks again wants to know now.
        path.listed?.let { known ->
            path.listed = null
            if (System.nanoTime() - known.at < FRESH) return known
        }
        if (path.share == null) {
            link(path).connect()
            return ServerFacts(true, 0, FileTime.fromMillis(0))
        }
        return facts(inShare(path) { it.getFileInformation(path.inShare) })
    }

    @Suppress("UNCHECKED_CAST")
    override fun <A : BasicFileAttributes> readAttributes(path: Path, type: Class<A>, vararg options: LinkOption): A {
        if (type != BasicFileAttributes::class.java) throw UnsupportedOperationException()
        return facts(server(path)) as A
    }

    override fun readAttributes(path: Path, attributes: String, vararg options: LinkOption): MutableMap<String, Any?> = facts(server(path)).run {
        val all = mapOf(
            "size" to size(), "lastModifiedTime" to lastModifiedTime(), "isDirectory" to isDirectory, "isRegularFile" to isRegularFile,
            "creationTime" to creationTime(), "fileKey" to fileKey(),
        )
        val wanted = attributes.substringAfter(':').split(',')
        if ("*" in wanted) all.toMutableMap() else wanted.associateWithTo(HashMap()) { all[it] ?: throw UnsupportedOperationException(attributes) }
    }

    override fun checkAccess(path: Path, vararg modes: AccessMode) { facts(server(path)) }

    override fun isSameFile(path: Path, path2: Path): Boolean {
        if (path == path2) return true
        // Most servers don't tell "Photo" from "photo"; the few that do have a number for each.
        if (path2 !is ServerPath || !path.toString().equals(path2.toString(), ignoreCase = true)) return false
        val id = facts(server(path)).fileKey()
        return id == null || id == facts(path2).fileKey()
    }

    override fun isHidden(path: Path) = path.fileName?.toString()?.startsWith(".") == true

    override fun newInputStream(path: Path, vararg options: OpenOption): InputStream = ServerReader(reading(server(path)))

    override fun newOutputStream(path: Path, vararg options: OpenOption): OutputStream {
        if (StandardOpenOption.CREATE_NEW !in options) throw UnsupportedOperationException("Kamiro never writes over a file")
        return ServerWriter(create(server(path)))
    }

    override fun newByteChannel(path: Path, options: MutableSet<out OpenOption>, vararg attrs: FileAttribute<*>): SeekableByteChannel {
        if (options.all { it == StandardOpenOption.READ }) return ServerChannel(reading(server(path)))
        // For Files.createFile and Files.write.
        if (StandardOpenOption.CREATE_NEW !in options) throw UnsupportedOperationException("Kamiro never writes over a file")
        return WritingChannel(ServerWriter(create(server(path))))
    }

    /** A file to read anywhere in it, for as long as it's open. */
    fun reading(path: ServerPath): ServerFile {
        fun open() = inShare(path) { share ->
            share.openFile(
                path.inShare, EnumSet.of(AccessMask.FILE_READ_DATA, AccessMask.FILE_READ_ATTRIBUTES), null, SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN, EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
            )
        }
        return ServerFile(path, ::open)
    }

    private fun create(path: ServerPath) = inShare(path, again = false) { share ->
        share.openFile(
            path.inShare, EnumSet.of(AccessMask.FILE_WRITE_DATA, AccessMask.FILE_WRITE_ATTRIBUTES, AccessMask.FILE_READ_ATTRIBUTES),
            EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL), EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ), SMB2CreateDisposition.FILE_CREATE,
            EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE),
        )
    }

    // Changing. Never tried twice: the first time may have worked before the line was cut.

    override fun createDirectory(dir: Path, vararg attrs: FileAttribute<*>) {
        val path = server(dir)
        if (path.names.size < 2) throw if (path.share != null) FileAlreadyExistsException(path.toString()) else AccessDeniedException(path.toString())
        inShare(path, again = false) { it.mkdir(path.inShare) }
    }

    override fun delete(path: Path) {
        val item = server(path)
        if (item.names.size < 2) throw AccessDeniedException(item.toString())
        inShare(item, again = false) { share ->
            share.open(item.inShare, EnumSet.of(AccessMask.DELETE), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null).use { it.deleteOnClose() }
        }
        // Another computer that has it open keeps it there until it lets go.
    }

    /** A change of name, in the same share. Refuses when something is already there. */
    override fun move(source: Path, target: Path, vararg options: CopyOption) {
        val from = server(source)
        val to = server(target)
        if (StandardCopyOption.REPLACE_EXISTING in options) throw UnsupportedOperationException("Kamiro never writes over a file")
        if (from.host != to.host || !from.share.equals(to.share, ignoreCase = true)) throw AtomicMoveNotSupportedException(from.toString(), to.toString(), "Not the same share")
        if (from.names.size < 2 || to.names.size < 2) throw AccessDeniedException(from.toString())
        val name = to.inShare
        try {
            inShare(from, again = false) { share ->
                share.open(from.inShare, EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
                    .use { it.rename(name, false) }
            }
        } catch (_: FileAlreadyExistsException) {
            throw FileAlreadyExistsException(to.toString())
        }
    }

    override fun copy(source: Path, target: Path, vararg options: CopyOption) {
        if (Files.isDirectory(source)) return createDirectory(target)
        Files.newInputStream(source).use { input -> newOutputStream(target, StandardOpenOption.CREATE_NEW).use { input.copyTo(it) } }
    }

    override fun <V : FileAttributeView> getFileAttributeView(path: Path, type: Class<V>, vararg options: LinkOption): V? {
        if (type != BasicFileAttributeView::class.java) return null
        val item = server(path)
        return type.cast(object : BasicFileAttributeView {
            override fun name() = "basic"
            override fun readAttributes(): BasicFileAttributes = facts(item)
            override fun setTimes(modified: FileTime?, accessed: FileTime?, created: FileTime?) {
                fun told(time: FileTime?) = time?.let { ServerTime.fromInstant(it.toInstant()) } ?: FileBasicInformation.DONT_SET
                inShare(item) { it.setFileInformation(item.inShare, FileBasicInformation(told(created), told(accessed), told(modified), FileBasicInformation.DONT_SET, 0)) }
            }
        })
    }

    override fun setAttribute(path: Path, attribute: String, value: Any?, vararg options: LinkOption) = throw UnsupportedOperationException()

    /** One share: its room, and whether two items are in the same one. */
    override fun getFileStore(path: Path): FileStore {
        val item = server(path)
        return ShareStore(checkNotNull(item.host), item.share?.lowercase() ?: throw AccessDeniedException(item.toString()), item)
    }

    private data class ShareStore(val host: String, val share: String) : FileStore() {
        private lateinit var item: ServerPath

        constructor(host: String, share: String, item: ServerPath) : this(host, share) {
            this.item = item
        }

        private val room by lazy { inShare(item) { it.shareInformation } }
        override fun name() = share
        override fun type() = "smb"
        override fun isReadOnly() = false
        override fun getTotalSpace() = room.totalSpace
        override fun getUsableSpace() = room.callerFreeSpace
        override fun getUnallocatedSpace() = room.freeSpace
        override fun supportsFileAttributeView(type: Class<out FileAttributeView>) = type == BasicFileAttributeView::class.java
        override fun supportsFileAttributeView(name: String) = name == "basic"
        override fun <V : FileStoreAttributeView> getFileStoreAttributeView(type: Class<V>): V? = null
        override fun getAttribute(attribute: String): Any = throw UnsupportedOperationException()
    }

    override fun getScheme() = "smb"
    override fun newFileSystem(uri: URI, env: MutableMap<String, *>): FileSystem = ServerFileSystem
    override fun getFileSystem(uri: URI): FileSystem = ServerFileSystem
    override fun getPath(uri: URI): Path = ServerPath.of(uri.toString())

    private const val FRESH = 5_000_000_000L
}

/** Every server is in this one: a path says which. */
object ServerFileSystem : FileSystem() {
    override fun provider(): FileSystemProvider = ServerFiles
    override fun close() = throw UnsupportedOperationException()
    override fun isOpen() = true
    override fun isReadOnly() = false
    override fun getSeparator() = "/"
    override fun getRootDirectories(): Iterable<Path> = emptyList()
    override fun getFileStores(): Iterable<FileStore> = emptyList()
    override fun supportedFileAttributeViews() = mutableSetOf("basic")
    override fun getPath(first: String, vararg more: String): Path = pathOf((listOf(first) + more).joinToString("/"))
    override fun getPathMatcher(pattern: String): PathMatcher = throw UnsupportedOperationException()
    override fun getUserPrincipalLookupService(): UserPrincipalLookupService = throw UnsupportedOperationException()
    override fun newWatchService(): WatchService = throw UnsupportedOperationException()
}
