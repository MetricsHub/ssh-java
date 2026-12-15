/*
 * To change this template, choose Tools | Templates
 * and open the template in the editor.
 */

package org.metricshub.ssh;

/*-
 * ╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲
 * SSH Java Client
 * ჻჻჻჻჻჻
 * Copyright (C) 2023 Metricshub
 * ჻჻჻჻჻჻
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * ╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱╲╱
 */

import com.trilead.ssh2.ChannelCondition;
import com.trilead.ssh2.Connection;
import com.trilead.ssh2.InteractiveCallback;
import com.trilead.ssh2.SCPClient;
import com.trilead.ssh2.SFTPException;
import com.trilead.ssh2.SFTPv3Client;
import com.trilead.ssh2.SFTPv3DirectoryEntry;
import com.trilead.ssh2.SFTPv3FileAttributes;
import com.trilead.ssh2.SFTPv3FileHandle;
import com.trilead.ssh2.Session;
import com.trilead.ssh2.sftp.ErrorCodes;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * SSH Client that lets you perform basic SSH operations
 * <ol>
 * <li>Instantiate the SSH Client
 * <li>Connect
 * <li>Authenticate
 * <li>Enjoy!
 * <li><b>DISCONNECT!</b>
 * </ol>
 *
 * @author Bertrand
 */
public class SshClient implements AutoCloseable {

	private static final Pattern DEFAULT_MASK_PATTERN = Pattern.compile(".*");

	private static final int READ_BUFFER_SIZE = 8192;

	/**
	 * Size of the SFTP read requests: 32 KiB, the largest read sshlib accepts
	 */
	private static final int SFTP_READ_SIZE = 32768;

	/**
	 * Depth of {@link #listFiles(String, String, boolean)} with subfolders
	 */
	private static final int LEGACY_MAX_DEPTH = 15;

	/**
	 * Largest byte array the JVM reliably allocates (HotSpot rejects the last few values below Integer.MAX_VALUE)
	 */
	private static final int MAX_ARRAY_SIZE = Integer.MAX_VALUE - 8;

	private String hostname;
	private Connection sshConnection = null;

	private Charset charset = null;

	/**
	 * Session object that needs to be closed when we disconnect
	 */
	private Session sshSession = null;

	/**
	 * SFTP client (one channel) shared by the file operations, opened on first use and closed by {@link #close()}
	 */
	private volatile SFTPv3Client sftpClient = null;

	/**
	 * Creates an SSHClient to connect to the specified hostname
	 *
	 * @param pHostname Hostname of the SSH server to connect to
	 */
	public SshClient(String pHostname) {
		this(pHostname, "");
	}

	/**
	 * Creates an SSHClient to connect to the specified hostname
	 *
	 * @param pHostname Hostname of the SSH server to connect to
	 * @param pLocale Locale used on the remote server (e.g. zh_CN.utf8)
	 */
	public SshClient(String pHostname, String pLocale) {
		this(pHostname, Utils.getCharsetFromLocale(pLocale));
	}

	/**
	 * Creates an SSHClient to connect to the specified hostname
	 *
	 * @param pHostname Hostname of the SSH server to connect to
	 * @param pCharset Charset used on the remote server
	 */
	public SshClient(String pHostname, Charset pCharset) {
		hostname = pHostname;
		charset = pCharset;
	}

	/**
	 * Connects the SSH Client to the SSH server
	 *
	 * @throws IOException
	 */
	public void connect() throws IOException {
		connect(0);
	}

	/**
	 * Connects the SSH client to the SSH server using the default SSH port (22).
	 *
	 * @param timeout Timeout in milliseconds
	 * @throws IOException when connection fails or when the server does not respond (SocketTimeoutException)
	 */
	public void connect(final int timeout) throws IOException {
		this.connect(timeout, 22);
	}

	/**
	 *  Connects the SSH client to the SSH server using a specified SSH port.
	 *
	 * @param timeout Timeout in milliseconds
	 * @param port SSH server port.
	 * @throws IOException when connection fails or when the server does not respond (SocketTimeoutException)
	 */
	public void connect(final int timeout, final int port) throws IOException {
		sshConnection = new Connection(hostname, port);
		sshConnection.connect(null, timeout, timeout);
	}

	/**
	 * Disconnects the SSH Client from the SSH server
	 * <p>
	 * Note: <b>This is important!</b> Otherwise, the listener thread will
	 * remain running forever!
	 * Use a try with resource instead or the {@link close} instead.
	 * @deprecated (since = "3.14.00", forRemoval = true)
	 */
	@Deprecated
	public void disconnect() {
		close();
	}

	/**
	 * Disconnects the SSH Client from the SSH server
	 * <p>
	 * Note: <b>This is important!</b> Otherwise, the listener thread will
	 * remain running forever!
	 */
	@Override
	public void close() {
		// Not synchronized: closing the channel is how another thread aborts a pending file operation
		final SFTPv3Client sftp = sftpClient;
		sftpClient = null;
		if (sftp != null) {
			sftp.close();
		}
		if (sshSession != null) {
			sshSession.close();
		}
		if (sshConnection != null) {
			sshConnection.close();
		}
	}

	/**
	 * Authenticate the SSH Client against the SSH server using a private key
	 *
	 * @deprecated (since = "3.14.00", forRemoval = true)
	 * @param username
	 * @param privateKeyFile
	 * @param password
	 * @return a boolean stating whether the authentication worked or not
	 * @throws IOException
	 */
	@Deprecated
	public boolean authenticate(String username, String privateKeyFile, String password) throws IOException {
		return authenticate(
			username,
			privateKeyFile != null ? new File(privateKeyFile) : null,
			password != null ? password.toCharArray() : null
		);
	}

	/**
	 * Authenticate the SSH Client against the SSH server using a private key
	 *
	 * @param username
	 * @param privateKeyFile
	 * @param password
	 * @return a boolean stating whether the authentication worked or not
	 * @throws IOException
	 */
	public boolean authenticate(String username, File privateKeyFile, char[] password) throws IOException {
		if (sshConnection.isAuthMethodAvailable(username, "publickey")) {
			return sshConnection.authenticateWithPublicKey(
				username,
				privateKeyFile,
				password != null ? String.valueOf(password) : null
			);
		}

		return false;
	}

	/**
	 * Authenticate the SSH Client against the SSH server using a password
	 *
	 * @deprecated (since = "3.14.00", forRemoval = true)
	 * @param username
	 * @param password
	 * @return a boolean stating whether the authentication worked or not
	 * @throws IOException
	 */
	@Deprecated
	public boolean authenticate(String username, String password) throws IOException {
		return authenticate(username, password != null ? password.toCharArray() : null);
	}

	/**
	 * Authenticate the SSH Client against the SSH server using a password.
	 * <p>
	 * The password is sent at most once: when the server offers the <code>password</code> method, its answer is the
	 * result, and a refused password is never sent again through <code>keyboard-interactive</code>.
	 * <code>keyboard-interactive</code> is used only when the server does not offer <code>password</code>; its
	 * conversation gets the password once, and a second password prompt aborts it and closes the connection.
	 *
	 * @param username
	 * @param password
	 * @return a boolean stating whether the authentication worked or not
	 * @throws IOException when the authentication fails for another reason than a refusal, or when a
	 *                     <code>keyboard-interactive</code> conversation asks for the password a second time (the
	 *                     connection is then closed)
	 */
	public boolean authenticate(String username, char[] password) throws IOException {
		final String passwordString = password != null ? String.valueOf(password) : null;

		if (sshConnection.isAuthMethodAvailable(username, "password")) {
			return sshConnection.authenticateWithPassword(username, passwordString);
		}

		if (sshConnection.isAuthMethodAvailable(username, "keyboard-interactive")) {
			return sshConnection.authenticateWithKeyboardInteractive(
				username,
				new InteractiveCallback() {
					private boolean passwordSent;

					@Override
					public String[] replyToChallenge(
						String name,
						String instruction,
						int numPrompts,
						String[] prompt,
						boolean[] echo
					) {
						final String[] challengeResponse = new String[numPrompts];
						for (int i = 0; i < numPrompts; i++) {
							// An echoed prompt is assumed to ask for the username, a hidden one for the password
							if (echo[i]) {
								challengeResponse[i] = username;
							} else if (passwordSent) {
								throw new IllegalStateException("The server asked for the password a second time");
							} else {
								challengeResponse[i] = passwordString;
								passwordSent = true;
							}
						}
						return challengeResponse;
					}
				}
			);
		}

		// If none of the above methods are available, just quit
		return false;
	}

	/**
	 * Authenticate the SSH Client against the SSH server using NO password
	 *
	 * @param username
	 * @return a boolean stating whether the authentication worked or not
	 * @throws IOException
	 */
	public boolean authenticate(String username) throws IOException {
		return sshConnection.authenticateWithNone(username);
	}

	/**
	 * Return information about the specified file on the connected system, in
	 * the same format as the PSL function <code>file()</code>
	 *
	 * @param filePath
	 *            Path to the file on the remote system
	 * @throws IOException
	 */
	public synchronized String readFileAttributes(String filePath) throws IOException {
		final SFTPv3Client sftpClient = sftp();

		// Read the file attributes
		SFTPv3FileAttributes fileAttributes = sftpClient.stat(filePath);

		// Determine the file type
		String fileType;
		if (fileAttributes.isRegularFile()) {
			fileType = "FILE";
		} else if (fileAttributes.isDirectory()) {
			fileType = "DIR";
		} else if (fileAttributes.isSymlink()) {
			fileType = "LINK";
		} else {
			fileType = "UNKNOWN";
		}

		// Build the result in the same format as the PSL function file()
		StringBuilder pslFileResult = new StringBuilder();
		pslFileResult
			.append(fileAttributes.mtime.toString())
			.append("\t")
			.append(fileAttributes.atime.toString())
			.append("\t-\t")
			.append(Integer.toString(fileAttributes.permissions & 0000777, 8))
			.append("\t")
			.append(fileAttributes.size.toString())
			.append("\t-\t")
			.append(fileType)
			.append("\t")
			.append(fileAttributes.uid.toString())
			.append("\t")
			.append(fileAttributes.gid.toString())
			.append("\t")
			.append(sftpClient.canonicalPath(filePath));

		// Return
		return pslFileResult.toString();
	}

	/**
	 * Returns the SFTP client of this SSH client, opened on first use and reused until {@link #close()}.
	 * Callers hold the lock of this instance while they use it.
	 *
	 * @return The SFTP client
	 * @throws IOException When the SFTP channel cannot be opened
	 * @throws IllegalStateException When not connected and authenticated yet
	 */
	private SFTPv3Client sftp() throws IOException {
		checkIfAuthenticated();
		// A local copy: close() may clear the field from another thread, without the lock
		SFTPv3Client sftp = sftpClient;
		if (sftp == null) {
			sftp = new SFTPv3Client(getSshConnection());
			sftpClient = sftp;
		}
		return sftp;
	}

	/**
	 * Returns the file size.
	 *
	 * @param filePath Path to the file on the remote system
	 * @return the file size
	 * @throws IOException if the file does not exist
	 */
	public synchronized long fileSize(final String filePath) throws IOException {
		return sftp().stat(filePath).size;
	}

	/**
	 * A regular file listed on the remote system
	 */
	public static class FileEntry {

		/**
		 * Path of the file: the listed directory, a slash and the file name
		 */
		public final String path;

		/**
		 * Size of the file, in bytes
		 */
		public final long size;

		/**
		 * Last modification time of the file, in seconds since the epoch
		 */
		public final long mtime;

		/**
		 * Last access time of the file, in seconds since the epoch
		 */
		public final long atime;

		/**
		 * Full mode of the file (st_mode, type bits included), or -1 when the server did not report it
		 */
		public final int permissions;

		/**
		 * Creates a file entry with no access time (0) and no permissions (-1)
		 *
		 * @param path Path of the file
		 * @param size Size of the file, in bytes
		 * @param mtime Last modification time of the file, in seconds since the epoch
		 */
		public FileEntry(final String path, final long size, final long mtime) {
			this(path, size, mtime, 0, -1);
		}

		/**
		 * Creates a file entry
		 *
		 * @param path Path of the file
		 * @param size Size of the file, in bytes
		 * @param mtime Last modification time of the file, in seconds since the epoch
		 * @param atime Last access time of the file, in seconds since the epoch
		 * @param permissions Full mode of the file (st_mode), or -1 when unknown
		 */
		public FileEntry(final String path, final long size, final long mtime, final long atime, final int permissions) {
			this.path = path;
			this.size = size;
			this.mtime = mtime;
			this.atime = atime;
			this.permissions = permissions;
		}
	}

	/**
	 * Bytes read from a remote file
	 */
	public static class ReadResult {

		/**
		 * The bytes read
		 */
		public final byte[] bytes;

		/**
		 * Size of the file when it was opened, in bytes
		 */
		public final long size;

		/**
		 * Creates a read result
		 *
		 * @param bytes The bytes read
		 * @param size Size of the file when it was opened, in bytes
		 */
		public ReadResult(final byte[] bytes, final long size) {
			this.bytes = bytes;
			this.size = size;
		}
	}

	/**
	 * Compiles a file name mask, matched case-insensitively with {@link java.util.regex.Matcher#find()}.
	 *
	 * @param regExpMask The regular expression, or null or empty to match every name
	 * @return The compiled mask
	 */
	private static Pattern compileMask(final String regExpMask) {
		return regExpMask != null && !regExpMask.isEmpty()
			? Pattern.compile(regExpMask, Pattern.CASE_INSENSITIVE)
			: DEFAULT_MASK_PATTERN;
	}

	/**
	 * Removes the trailing slash of a directory path, so that a file name can be appended after a slash.
	 *
	 * @param remoteDirectoryPath The directory path
	 * @return The path without its trailing slash ("/" becomes an empty string)
	 */
	private static String stripTrailingSlash(final String remoteDirectoryPath) {
		return remoteDirectoryPath.endsWith("/")
			? remoteDirectoryPath.substring(0, remoteDirectoryPath.length() - 1)
			: remoteDirectoryPath;
	}

	/**
	 * Returns the attributes of a directory entry, those of its target when the entry is a symbolic link.
	 *
	 * @param sftpClient The SFTP client
	 * @param path The path of the entry
	 * @param entry The directory entry
	 * @return The attributes, or null when the entry is a dangling symbolic link or its target cannot be read
	 * @throws IOException When the communication with the remote host fails
	 */
	private static SFTPv3FileAttributes followSymlink(
		final SFTPv3Client sftpClient,
		final String path,
		final SFTPv3DirectoryEntry entry
	) throws IOException {
		if (!entry.attributes.isSymlink()) {
			return entry.attributes;
		}
		try {
			return sftpClient.stat(path);
		} catch (SFTPException e) {
			return null;
		}
	}

	private static void listSubDirectory(
		SFTPv3Client sftpClient,
		String remoteDirectoryPath,
		Pattern fileMaskPattern,
		int maxDepth,
		List<FileEntry> entries
	) throws IOException {
		final String directoryPath = stripTrailingSlash(remoteDirectoryPath);
		for (SFTPv3DirectoryEntry entry : sftpClient.ls(remoteDirectoryPath)) {
			final String filename = entry.filename;
			if (filename.equals(".") || filename.equals("..")) {
				continue;
			}

			final String filePath = directoryPath + "/" + filename;

			// READDIR reports lstat attributes: a directory here is never a symbolic link to one, which could loop
			if (entry.attributes.isDirectory()) {
				if (maxDepth > 1) {
					// A subdirectory that cannot be listed (permission denied, removed meanwhile) has no file: the files
					// of the other directories are kept. Only the failure of the specified directory itself propagates
					try {
						listSubDirectory(sftpClient, filePath, fileMaskPattern, maxDepth - 1, entries);
					} catch (SFTPException e) {
						// Skipped
					}
				}
				continue;
			}

			if (!fileMaskPattern.matcher(filename).find()) {
				continue;
			}

			final SFTPv3FileAttributes attributes = followSymlink(sftpClient, filePath, entry);
			// The server may leave out the size or the times: an entry without size or mtime is skipped, a missing
			// atime is 0 like in FileEntry(String, long, long)
			if (attributes != null && attributes.isRegularFile() && attributes.size != null && attributes.mtime != null) {
				entries.add(
					new FileEntry(
						filePath,
						attributes.size,
						attributes.mtime,
						attributes.atime != null ? attributes.atime : 0,
						attributes.permissions
					)
				);
			}
		}
	}

	/**
	 * List the regular files of the specified directory through SFTP, with up to 15 levels of subdirectories.
	 *
	 * @param remoteDirectoryPath The path to the directory to list on the remote host
	 * @param regExpFileMask A regular expression that the names of the listed files must contain
	 * (case-insensitive, {@link java.util.regex.Matcher#find()}); null or empty to list every file
	 * @param includeSubfolders Whether to list subdirectories as well (no more than 15 levels)
	 * @return The files of the specified directory
	 *
	 * @throws IOException When something bad happens while communicating with the remote host
	 * @throws IllegalStateException If called while not yet connected
	 * @see #listFiles(String, String, int)
	 */
	public List<FileEntry> listFiles(String remoteDirectoryPath, String regExpFileMask, boolean includeSubfolders)
		throws IOException {
		return listFiles(remoteDirectoryPath, regExpFileMask, includeSubfolders ? LEGACY_MAX_DEPTH : 1);
	}

	/**
	 * List the regular files of the specified directory through SFTP. Symbolic links to regular files are
	 * followed: the entry carries the attributes of the target. Dangling links are skipped. Subdirectories are
	 * found with lstat semantics, so symbolic links to directories are never descended into. Files whose size or
	 * modification time the server does not report are skipped. A subdirectory that cannot be
	 * listed is skipped: only the failure of the specified directory propagates.
	 *
	 * @param remoteDirectoryPath The path to the directory to list on the remote host
	 * @param regExpFileMask A regular expression that the names of the listed files must contain
	 * (case-insensitive, {@link java.util.regex.Matcher#find()}); null or empty to list every file
	 * @param maxDepth Levels to list: 1 lists only the entries of the specified directory, 2 adds those of its
	 * subdirectories, and so on (values below 1 behave as 1)
	 * @return The files of the specified directory
	 *
	 * @throws IOException When something bad happens while communicating with the remote host
	 * @throws IllegalStateException If called while not yet connected
	 */
	public synchronized List<FileEntry> listFiles(
		final String remoteDirectoryPath,
		final String regExpFileMask,
		final int maxDepth
	) throws IOException {
		final List<FileEntry> entries = new ArrayList<>();
		listSubDirectory(sftp(), remoteDirectoryPath, compileMask(regExpFileMask), maxDepth, entries);
		return entries;
	}

	/**
	 * List the subdirectories of the specified directory through SFTP, with lstat semantics: symbolic links to
	 * directories are not listed, so that a walk never descends into a link.
	 *
	 * @param remoteDirectoryPath The path to the directory to list on the remote host
	 * @param regExpMask A regular expression that the names of the listed subdirectories must contain
	 * (case-insensitive, {@link java.util.regex.Matcher#find()}); null or empty to list every subdirectory
	 * @return The paths of the subdirectories: the specified directory, a slash and the subdirectory name
	 *
	 * @throws IOException When something bad happens while communicating with the remote host
	 * @throws IllegalStateException If called while not yet connected
	 */
	public synchronized List<String> listSubdirectories(final String remoteDirectoryPath, final String regExpMask)
		throws IOException {
		final SFTPv3Client sftpClient = sftp();
		final Pattern maskPattern = compileMask(regExpMask);
		final String directoryPath = stripTrailingSlash(remoteDirectoryPath);
		final List<String> subdirectories = new ArrayList<>();
		for (SFTPv3DirectoryEntry entry : sftpClient.ls(remoteDirectoryPath)) {
			final String name = entry.filename;
			// READDIR reports lstat attributes: a symbolic link to a directory is not a directory here
			if (
				!name.equals(".") && !name.equals("..") && entry.attributes.isDirectory() && maskPattern.matcher(name).find()
			) {
				subdirectories.add(directoryPath + "/" + name);
			}
		}
		return subdirectories;
	}

	/**
	 * Read the specified file over the SSH session that was established.
	 *
	 * @param remoteFilePath
	 *            Path to the file to be read on the remote host
	 * @param readOffset
	 *            Offset to read from
	 * @param readSize
	 *            Amount of bytes to be read (null to read up to the end of the file)
	 * @return The content of the file read, decoded with the charset of this client
	 *
	 * @throws java.nio.file.NoSuchFileException
	 *             when the file does not exist
	 * @throws IOException
	 *             when something gets wrong while reading the file (we get
	 *             disconnected, for example, or we couldn't read the file), or when
	 *             more than 2 GiB would be read
	 * @throws IllegalArgumentException
	 *             when readOffset or readSize is negative
	 * @throws IllegalStateException
	 *             when the session hasn't been properly authenticated first
	 */
	public synchronized String readFile(String remoteFilePath, Long readOffset, Integer readSize) throws IOException {
		Utils.checkNonNullField(charset, "charset");
		final ReadResult result = read(
			remoteFilePath,
			readOffset != null ? readOffset : 0,
			readSize != null ? readSize : Long.MAX_VALUE
		);
		return new String(result.bytes, charset);
	}

	/**
	 * Reads bytes of the specified file through SFTP.
	 *
	 * @param remoteFilePath Path to the file to be read on the remote host
	 * @param offset Offset to read from
	 * @param length Maximum number of bytes to read
	 * @return The bytes read (fewer than length at the end of the file, none when offset is beyond the size)
	 * and the size of the file when it was opened
	 * @throws java.nio.file.NoSuchFileException When the file does not exist
	 * @throws IOException When something bad happens while reading the file, or when the path is a directory
	 * @throws IllegalArgumentException When offset or length is negative
	 * @throws IllegalStateException When not connected and authenticated yet
	 */
	public synchronized ReadResult readBytes(final String remoteFilePath, final long offset, final int length)
		throws IOException {
		return read(remoteFilePath, offset, length);
	}

	/**
	 * Reads up to length bytes of the specified file from offset, without going past the size of the file when it
	 * was opened. Callers hold the lock of this instance.
	 *
	 * @param remoteFilePath Path to the file to be read on the remote host
	 * @param offset Offset to read from
	 * @param length Maximum number of bytes to read
	 * @return The bytes read and the size of the file when it was opened
	 * @throws IOException When the file cannot be read or is a directory, or when more than 2 GiB would be read
	 */
	private ReadResult read(final String remoteFilePath, final long offset, final long length) throws IOException {
		if (offset < 0 || length < 0) {
			throw new IllegalArgumentException("Negative offset or length: " + offset + ", " + length);
		}
		final SFTPv3Client sftpClient = sftp();
		final SFTPv3FileHandle handle;
		try {
			handle = sftpClient.openFileRO(remoteFilePath);
		} catch (SFTPException e) {
			if (e.getServerErrorCode() == ErrorCodes.SSH_FX_NO_SUCH_FILE) {
				final NoSuchFileException notFound = new NoSuchFileException(remoteFilePath, null, e.getMessage());
				notFound.initCause(e);
				throw notFound;
			}
			throw e;
		}

		try {
			final SFTPv3FileAttributes attributes = sftpClient.fstat(handle);
			// Some servers open a directory and read its raw entries
			if (attributes.isDirectory()) {
				throw new IOException(remoteFilePath + " is a directory");
			}
			final Long size = attributes.size;
			if (size == null) {
				throw new IOException("Couldn't get the size of " + remoteFilePath);
			}

			if (size == 0 && attributes.isRegularFile()) {
				// procfs reports 0 for files that have data: read what is there, up to the requested length
				return new ReadResult(readToEnd(sftpClient, handle, remoteFilePath, offset, length), 0);
			}

			final long toRead = Math.max(0, Math.min(length, size - offset));
			if (toRead > MAX_ARRAY_SIZE) {
				throw new IOException("Cannot read " + toRead + " bytes of " + remoteFilePath + " at once");
			}

			final byte[] bytes = new byte[(int) toRead];
			int total = 0;
			while (total < bytes.length) {
				final int bytesRead = sftpClient.read(
					handle,
					offset + total,
					bytes,
					total,
					Math.min(bytes.length - total, SFTP_READ_SIZE)
				);
				if (bytesRead <= 0) {
					// The file shrank since it was opened
					break;
				}
				total += bytesRead;
			}
			return new ReadResult(total == bytes.length ? bytes : Arrays.copyOf(bytes, total), size);
		} finally {
			sftpClient.closeFile(handle);
		}
	}

	/**
	 * Reads an open file from offset until its end or length bytes, whichever comes first.
	 *
	 * @param sftpClient The SFTP client
	 * @param handle Handle of the open file
	 * @param remoteFilePath Path to the file, for the error message
	 * @param offset Offset to read from
	 * @param length Maximum number of bytes to read
	 * @return The bytes read
	 * @throws IOException When the file cannot be read, or when more than 2 GiB would be read
	 */
	private static byte[] readToEnd(
		final SFTPv3Client sftpClient,
		final SFTPv3FileHandle handle,
		final String remoteFilePath,
		final long offset,
		final long length
	) throws IOException {
		final ByteArrayOutputStream output = new ByteArrayOutputStream();
		final byte[] buffer = new byte[SFTP_READ_SIZE];
		long total = 0;
		while (total < length) {
			final int bytesRead = sftpClient.read(
				handle,
				offset + total,
				buffer,
				0,
				(int) Math.min(length - total, SFTP_READ_SIZE)
			);
			if (bytesRead <= 0) {
				break;
			}
			total += bytesRead;
			if (total > MAX_ARRAY_SIZE) {
				throw new IOException("Cannot read more than " + MAX_ARRAY_SIZE + " bytes of " + remoteFilePath + " at once");
			}
			output.write(buffer, 0, bytesRead);
		}
		return output.toByteArray();
	}

	/**
	 * Removes a list of files on the remote system.
	 *
	 * @param remoteFilePathArray Array of paths to the files to be deleted on the remote host
	 * @throws IOException when something bad happens while deleting the file
	 * @throws IllegalStateException when not connected and authenticated yet
	 */
	public synchronized void removeFile(String[] remoteFilePathArray) throws IOException {
		checkIfAuthenticated();

		try {
			// Remove the files
			final SFTPv3Client sftpClient = sftp();
			for (String remoteFilePath : remoteFilePathArray) {
				sftpClient.rm(remoteFilePath);
			}
		} catch (IOException e) {
			// Okay, we got an issue here with the SFTP client
			// We're going to try again but with a good old "rm" command...

			Session rmSession = null;
			try {
				for (String remoteFilePath : remoteFilePathArray) {
					rmSession = sshConnection.openSession();
					rmSession.execCommand("/usr/bin/rm -f \"" + remoteFilePath + "\"");
					rmSession.waitForCondition(ChannelCondition.CLOSED | ChannelCondition.EOF, 5000);
				}
			} catch (IOException e1) {
				throw e1;
			} finally {
				if (rmSession != null) {
					rmSession.close();
				}
			}
		}
	}

	/**
	 * Removes the specified file on the remote system.
	 *
	 * @param remoteFilePath
	 * @throws IOException
	 * @throws IllegalStateException
	 */
	public void removeFile(String remoteFilePath) throws IOException {
		removeFile(new String[] { remoteFilePath });
	}

	/**
	 * Represents the result of a command execution
	 *
	 * @author bertrand
	 *
	 */
	public static class CommandResult {

		/**
		 * Whether the command was successful or not
		 */
		public boolean success = true;

		/**
		 * How much time was taken by the execution itself (not counting the
		 * connection time), in seconds
		 */
		public float executionTime = 0;

		/**
		 * The exit code (status) returned by the command (process return code).
		 * <code>null</code> if unsupported by the remote platform.
		 */
		public Integer exitStatus = null;

		/**
		 * The result of the command (stdout and stderr is merged into result)
		 */
		public String result = "";
	}

	/**
	 * Executes a command through the SSH connection
	 *
	 * @param command	The command to be executed
	 * @return a CommandResult object with the result of the execution
	 * @throws IllegalStateException when the connection is not established first
	 * @throws IOException when there is a problem while communicating with the remote system
	 */
	public CommandResult executeCommand(String command) throws IOException {
		return executeCommand(command, 0);
	}

	/**
	 * Executes a command through the SSH connection
	 *
	 * @param command	The command to be executed
	 * @param timeout	Milliseconds after which the command is considered failed
	 * @return a CommandResult object with the result of the execution
	 * @throws IllegalStateException when the connection is not established first
	 * @throws IOException when there is a problem while communicating with the remote system
	 */
	public CommandResult executeCommand(String command, int timeout) throws IOException {
		openSession();

		InputStream stdout = sshSession.getStdout();
		InputStream stderr = sshSession.getStderr();
		// DO NOT request for a PTY, as Trilead SSH's execCommand() would get stuck on AIX...
		//sshSession.requestPTY("dumb", 10000, 24, 640, 480, new byte[] {53, 0, 0, 0, 0, 0}); // request for a wiiiiide terminal

		// Initialization
		CommandResult commandResult = new CommandResult();

		// Output to a byte stream
		try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
			// Time to be remembered
			long startTime = System.currentTimeMillis();
			long timeoutTime;
			if (timeout > 0) {
				timeoutTime = startTime + timeout;
			} else {
				// If no timeout, we use the max long value for the time when we're supposed to stop
				timeoutTime = Long.MAX_VALUE;
			}

			// Run the command
			sshSession.execCommand(command);

			int waitForCondition = 0;
			long currentTime;
			// CHECKSTYLE:OFF
			while (
				!hasSessionClosed(waitForCondition) &&
				!hasEndOfFileSession(waitForCondition) &&
				((currentTime = System.currentTimeMillis()) < timeoutTime)
			) {
				// Wait for new data (timeout = 5 seconds)
				waitForCondition = waitForNewData(Math.min(timeoutTime - currentTime, 5000));

				// Print available data (if any)
				if (hasStdoutData(waitForCondition)) {
					transferAllBytes(stdout, output);
				}

				if (hasStderrData(waitForCondition)) {
					transferAllBytes(stderr, output);
				}
			}
			// CHECKSTYLE:ON

			// What time is it?
			currentTime = System.currentTimeMillis();
			if (currentTime >= timeoutTime) {
				// If we exceeded the timeout, we're not successful

				// Build the "timed out" result
				commandResult.success = false;
				commandResult.result = "Timeout (" + timeout / 1000 + " seconds)";
			} else {
				// We completed in time

				// Execution time (in seconds)
				commandResult.executionTime = (currentTime - startTime) / 1000;

				// Read exit status, when available
				waitForCondition = sshSession.waitForCondition(ChannelCondition.EXIT_STATUS, 5000);
				if ((waitForCondition & ChannelCondition.EXIT_STATUS) != 0) {
					commandResult.exitStatus = sshSession.getExitStatus();
				}

				// Stringify the stdout stream
				commandResult.result = new String(output.toByteArray(), charset);
			}
		}

		// Return
		return commandResult;
	}

	/**
	 * Starts an interactive session.
	 *
	 * @param in Where the input is coming from (typically System.in)
	 * @param out Where the output has to go (e.g. System.out)
	 * @throws IllegalStateException when not connected and authenticated
	 * @throws IOException in case of communication problems with the host
	 * @throws InterruptedException when a thread is interrupted
	 */
	public void interactiveSession(InputStream in, OutputStream out) throws IOException, InterruptedException {
		openSession();

		openTerminal();

		// Pipe specified InputStream to SSH's stdin -- use a separate thread
		BufferedReader inputReader = new BufferedReader(new InputStreamReader(in));
		OutputStream outputWriter = sshSession.getStdin();
		Thread stdinPipeThread = new Thread() {
			@Override
			public void run() {
				try {
					String line;
					while ((line = inputReader.readLine()) != null) {
						outputWriter.write(line.getBytes());
						outputWriter.write('\n');
					}
				} catch (Exception e) {
					// Things ended up badly. Exit thread.
				}
				// End of the input stream. We need to exit.
				// Let's close the session so the main thread exits nicely.
				sshSession.close();
			}
		};
		stdinPipeThread.setDaemon(true);
		stdinPipeThread.start();

		// Now, pipe stdout and stderr to specified OutputStream
		InputStream stdout = sshSession.getStdout();
		InputStream stderr = sshSession.getStderr();

		int waitForCondition = 0;
		while (!hasSessionClosed(waitForCondition) && !hasEndOfFileSession(waitForCondition)) {
			// Wait for new data (timeout = 5 seconds)
			waitForCondition = waitForNewData(5000L);

			// Print available data (if any)
			if (hasStdoutData(waitForCondition)) {
				transferAllBytes(stdout, out);
			}

			if (hasStderrData(waitForCondition)) {
				transferAllBytes(stderr, out);
			}
		}

		// Attempt to interrupt the stdinPipeThread thread
		// (may be useless if we're reading a blocking InputStream like System.in)
		if (stdinPipeThread.isAlive()) {
			stdinPipeThread.interrupt();
		}
	}

	/**
	 * Copy a file to the remote host through SCP
	 *
	 * @param localFilePath
	 * @param remoteFilename
	 * @param remoteDirectory
	 * @param fileMode
	 * @throws IOException
	 */
	public void scp(String localFilePath, String remoteFilename, String remoteDirectory, String fileMode)
		throws IOException {
		checkIfAuthenticated();

		// Create the SCP client
		SCPClient scpClient = new SCPClient(sshConnection);

		// Copy the file
		scpClient.put(localFilePath, remoteFilename, remoteDirectory, fileMode);
	}

	/**
	 * Open a SSH Session.
	 *
	 * @throws IOException When an I/O error occurred.
	 */
	public void openSession() throws IOException {
		checkIfConnected();
		checkIfAuthenticated();

		// Open a shell session
		sshSession = getSshConnection().openSession();
	}

	/**
	 * Open a Terminal
	 * request for a wiiiiide terminal, with no ECHO (see https://tools.ietf.org/html/rfc4254#section-8)
	 *
	 * @throws IOException When an I/O error occurred.
	 */
	public void openTerminal() throws IOException {
		checkIfConnected();
		checkIfAuthenticated();
		checkIfSessionOpened();

		getSshSession().requestPTY("dumb", 10000, 24, 640, 480, new byte[] { 53, 0, 0, 0, 0, 0 });
		getSshSession().startShell();
	}

	/**
	 * Write into the SSH session.
	 *
	 * @param text The text to be written.
	 * @throws IOException When an I/O error occurred.
	 */
	public void write(final String text) throws IOException {
		if (text == null || text.isEmpty()) {
			return;
		}

		checkIfConnected();
		checkIfAuthenticated();
		checkIfSessionOpened();

		Utils.checkNonNullField(charset, "charset");

		final OutputStream outputStream = getSshSession().getStdin();
		Utils.checkNonNullField(outputStream, "Stdin");

		// Replace "\n" string with write of '\n' character.
		final String[] split = text.split("\\R", -1);
		if (split.length == 1) {
			outputStream.write(text.getBytes(charset));
		} else {
			for (int i = 0; i < split.length; i++) {
				if (split[i].length() != 0) {
					outputStream.write(split[i].getBytes(charset));
				}

				if (i < split.length - 1) {
					outputStream.write('\n');
				}
			}
		}

		outputStream.flush();
	}

	/**
	 * Read the stdout and stderr from the SSH session.
	 *
	 * @param size The buffer size of stdout and/or stderr to be read. (If less than 0 all data)
	 * @param timeout Timeout in seconds
	 *
	 * @return An optional with all the data read (stdout and stderr). Empty if nothing was read.
	 * @throws IOException When an I/O error occurred.
	 */
	public Optional<String> read(final int size, final int timeout) throws IOException {
		Utils.checkArgumentNotZeroOrNegative(timeout, "timeout");

		checkIfConnected();
		checkIfAuthenticated();
		checkIfSessionOpened();

		Utils.checkNonNullField(charset, "charset");

		final InputStream stdout = getSshSession().getStdout();
		final InputStream stderr = getSshSession().getStderr();
		Utils.checkNonNullField(stdout, "stdout");
		Utils.checkNonNullField(stderr, "stderr");

		try (ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream()) {
			// Wait for new data
			final int waitForCondition = waitForNewData(timeout * 1000L);

			final boolean stdoutData = hasStdoutData(waitForCondition);
			final boolean stderrData = hasStderrData(waitForCondition);

			// read stdout
			int stdoutRead = 0;
			if (stdoutData) {
				stdoutRead = transferBytes(stdout, byteArrayOutputStream, size);
				if (size > 0 && stdoutRead >= size) {
					return Optional.of(new String(byteArrayOutputStream.toByteArray(), charset));
				}
			}

			// If still bytes to read or no stdout, read stderr
			if (stderrData) {
				transferBytes(stderr, byteArrayOutputStream, size - stdoutRead);
			}

			return stdoutData || stderrData
				? Optional.of(new String(byteArrayOutputStream.toByteArray(), charset))
				: Optional.empty();
		}
	}

	/**
	 * Check if the waitForCondition bit mask contains the timeout condition.
	 *
	 * @param waitForCondition The waitForCondition bit mask
	 * @return true if the bit mask contains the condition, false otherwise
	 */
	static boolean hasTimeoutSession(final int waitForCondition) {
		return (waitForCondition & ChannelCondition.TIMEOUT) != 0;
	}

	/**
	 * Check if the waitForCondition bit mask contains the end of file condition.
	 *
	 * @param waitForCondition The waitForCondition bit mask
	 * @return true if the bit mask contains the condition, false otherwise
	 */
	static boolean hasEndOfFileSession(final int waitForCondition) {
		return (waitForCondition & ChannelCondition.EOF) != 0;
	}

	/**
	 * Check if the waitForCondition bit mask contains the session closed condition.
	 *
	 * @param waitForCondition The waitForCondition bit mask
	 * @return true if the bit mask contains the condition, false otherwise
	 */
	static boolean hasSessionClosed(final int waitForCondition) {
		return (waitForCondition & ChannelCondition.CLOSED) != 0;
	}

	/**
	 * Check if the waitForCondition bit mask contains the stdout data condition.
	 *
	 * @param waitForCondition The waitForCondition bit mask
	 * @return true if the bit mask contains the condition, false otherwise
	 */
	static boolean hasStdoutData(final int waitForCondition) {
		return (waitForCondition & ChannelCondition.STDOUT_DATA) != 0;
	}

	/**
	 * Check if the waitForCondition bit mask contains the stderr data condition.
	 *
	 * @param waitForCondition The waitForCondition bit mask
	 * @return true if the bit mask contains the condition, false otherwise
	 */
	static boolean hasStderrData(final int waitForCondition) {
		return (waitForCondition & ChannelCondition.STDERR_DATA) != 0;
	}

	/**
	 * <p>Wait until the session contains at least one of the condition:
	 * <li>stdout data</li>
	 * <li>stderr data</li>
	 * <li>end of file</li>
	 * <li>session closed</li>
	 * </p>
	 * @param timeout Timeout in milliseconds
	 * @return A bit mask specifying all current conditions that are true
	 */
	int waitForNewData(final long timeout) {
		return sshSession.waitForCondition(
			ChannelCondition.STDOUT_DATA | ChannelCondition.STDERR_DATA | ChannelCondition.EOF | ChannelCondition.CLOSED,
			timeout
		);
	}

	/**
	 * Check if the SSH connection exists.
	 */
	void checkIfConnected() {
		if (getSshConnection() == null) {
			throw new IllegalStateException("Connection is required first");
		}
	}

	/**
	 * Check if already authenticate.
	 */
	void checkIfAuthenticated() {
		if (getSshConnection() == null || !getSshConnection().isAuthenticationComplete()) {
			throw new IllegalStateException("Authentication is required first");
		}
	}

	/**
	 * Check if the SSH session exists.
	 */
	public void checkIfSessionOpened() {
		if (getSshSession() == null) {
			throw new IllegalStateException("SSH session should be opened first");
		}
	}

	/**
	 * Read all the bytes from the inputstream and write them into a string in the outputstream.
	 *
	 * @param inputStream The inputStream.
	 * @param outputStream The outputstream.
	 * @return The total number of copy bytes.
	 * @throws IOException When an I/O error occurred.
	 */
	static int transferAllBytes(final InputStream inputStream, final OutputStream outputStream) throws IOException {
		return transferBytes(inputStream, outputStream, -1);
	}

	/**
	 * Read a size number of bytes from the inputstream and write them into a string in the outputstream.
	 *
	 * @param inputStream The inputStream.
	 * @param outputStream The outputstream.
	 * @param size the number of bytes to copy. If the size is negative or zero, it copy all the bytes from the inputstream.
	 * @return The total number of copy bytes.
	 * @throws IOException When an I/O error occurred.
	 */
	static int transferBytes(final InputStream inputStream, final OutputStream outputStream, final int size)
		throws IOException {
		final int bufferSize = size > 0 && size < READ_BUFFER_SIZE ? size : READ_BUFFER_SIZE;
		final byte[] buffer = new byte[bufferSize];

		int total = 0;
		int bytesRead = 0;

		while (inputStream.available() > 0 && (bytesRead = inputStream.read(buffer)) > 0) {
			final int bytesCopy = Math.min(bytesRead, READ_BUFFER_SIZE);

			outputStream.write(Arrays.copyOf(buffer, bytesCopy));
			outputStream.flush();

			total += bytesRead;

			if (size > 0 && total >= size) {
				return total;
			}
		}
		return total;
	}

	Connection getSshConnection() {
		return sshConnection;
	}

	Session getSshSession() {
		return sshSession;
	}
}
